import asyncio
import hashlib
import hmac
import json
import logging
import os
import sqlite3
import threading
import time
import uuid
from contextlib import asynccontextmanager
from pathlib import Path
from typing import Optional

import paho.mqtt.client as mqtt
import uvicorn
from fastapi import Depends, FastAPI, Header, HTTPException, Query, WebSocket, WebSocketDisconnect
from fastapi.responses import HTMLResponse
from fastapi.staticfiles import StaticFiles
from pydantic import BaseModel, Field
MQTT_HOST = os.getenv("MQTT_HOST", "localhost")
MQTT_PORT = int(os.getenv("MQTT_PORT", "1883"))
TOPIC_ROOT = os.getenv("TOPIC_ROOT", "iat/bobo/esp32")
API_KEY = os.getenv("API_KEY", "change-me")
BASE_URL = os.getenv("BASE_URL", "http://localhost:8000")
HTTP_PORT = int(os.getenv("HTTP_PORT", "8000"))
FIRMWARE_DIR = Path(os.getenv("FIRMWARE_DIR", "firmware"))
DB_PATH = os.getenv("DB_PATH", "rpi_interface.db")
DEVICE_TOKENS = {
    "drone-alpha-01": "token-01",
    "wokwi-esp32-01": "token-01",
    "esp32-123": "token-123"
}

OFFLINE_AFTER = 10.0
ACK_TIMEOUT = 10.0  # <-- УВЕЛИЧЕНО ДО 10 СЕКУНД ДЛЯ CLOUDFLARE
ACK_RETRIES = 2    

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")
log = logging.getLogger("rpi-interface")
FIRMWARE_DIR.mkdir(exist_ok=True)
class Db:
    def __init__(self, path: str):
        self.conn = sqlite3.connect(path, check_same_thread=False)
        self.conn.row_factory = sqlite3.Row
        self.lock = threading.Lock()
        with self.lock:
            self.conn.executescript(
                """
                CREATE TABLE IF NOT EXISTS devices(
                    id TEXT PRIMARY KEY, fw TEXT, online INTEGER DEFAULT 0,
                    last_seen REAL, state TEXT DEFAULT '{}', config TEXT DEFAULT '{}');
                CREATE TABLE IF NOT EXISTS telemetry(
                    id INTEGER PRIMARY KEY AUTOINCREMENT, dev TEXT, ts REAL, data TEXT);
                CREATE INDEX IF NOT EXISTS ix_tel ON telemetry(dev, ts);
                CREATE TABLE IF NOT EXISTS events(
                    id INTEGER PRIMARY KEY AUTOINCREMENT, ts REAL, dev TEXT, level TEXT, msg TEXT);
                """
            )

    def run(self, sql: str, args: tuple = ()):
        with self.lock:
            cur = self.conn.execute(sql, args)
            self.conn.commit()
            return cur

    def all(self, sql: str, args: tuple = ()) -> list[dict]:
        with self.lock:
            return [dict(r) for r in self.conn.execute(sql, args).fetchall()]


db = Db(DB_PATH)

loop: asyncio.AbstractEventLoop
device_ws: dict[str, WebSocket] = {}
client_ws: set[WebSocket] = set()
pending: dict[str, asyncio.Future] = {}


def device_row(d: dict) -> dict:
    return {
        "id": d["id"], "fw": d["fw"], "online": bool(d["online"]),
        "last_seen": d["last_seen"], "state": json.loads(d["state"] or "{}"),
        "config": json.loads(d["config"] or "{}"),
    }


async def broadcast(msg: dict):
    text = json.dumps(msg, ensure_ascii=False)
    for c in list(client_ws):
        try:
            asyncio.create_task(c.send_text(text)) 
        except Exception:
            client_ws.discard(c)


async def event(dev: str, level: str, msg: str):
    now = time.time()
    db.run("INSERT INTO events(ts, dev, level, msg) VALUES(?,?,?,?)", (now, dev, level, msg))
    getattr(log, "warning" if level != "info" else "info")("[%s] %s", dev, msg)
    await broadcast({"type": "event", "ts": now, "dev": dev, "level": level, "msg": msg})


async def set_online(dev: str, online: bool, fw: Optional[str] = None, state: Optional[dict] = None):
    rows = db.all("SELECT online FROM devices WHERE id=?", (dev,))
    was = bool(rows and rows[0]["online"])
    if not rows:
        db.run("INSERT INTO devices(id) VALUES(?)", (dev,))
    if online:
        db.run(
            "UPDATE devices SET online=1, last_seen=?, fw=COALESCE(?, fw), state=COALESCE(?, state) WHERE id=?",
            (time.time(), fw, json.dumps(state) if state else None, dev),
        )
    else:
        db.run("UPDATE devices SET online=0 WHERE id=?", (dev,))
    if online != was:
        await event(dev, "info" if online else "warning", "устройство подключено" if online else "устройство отключено")
        await broadcast({"type": "status", "dev": dev, "online": online})


async def on_device_message(dev: str, ch: str, data: dict):
    if ch == "telemetry":
        db.run("INSERT INTO telemetry(dev, ts, data) VALUES(?,?,?)", (dev, time.time(), json.dumps(data)))
        await set_online(dev, True, fw=data.get("fw"), state=data)
        await broadcast({"type": "telemetry", "dev": dev, "data": data})
    elif ch == "status":
        online = bool(data.get("online", True))
        await set_online(dev, online, fw=data.get("fw"))
    elif ch == "ack":
        cmd_id = data.get("id", "")
        log.info(f"Получен ACK от {dev} для команды {cmd_id}") 
        fut = pending.get(cmd_id)
        if fut and not fut.done():
            fut.set_result(data)


mqttc = mqtt.Client(mqtt.CallbackAPIVersion.VERSION2, client_id="rpi-bridge-" + uuid.uuid4().hex[:6])

def _on_connect(client, userdata, flags, reason_code, properties=None):
    log.info("MQTT подключён к %s:%s (%s)", MQTT_HOST, MQTT_PORT, reason_code)
    client.subscribe([(f"{TOPIC_ROOT}/+/telemetry", 0), (f"{TOPIC_ROOT}/+/status", 1), (f"{TOPIC_ROOT}/+/ack", 1)])

def _on_message(client, userdata, m):
    parts = m.topic.split("/")
    try:
        data = json.loads(m.payload)
    except ValueError:
        return
    if isinstance(data, dict):
        asyncio.run_coroutine_threadsafe(on_device_message(parts[-2], parts[-1], data), loop)

mqttc.on_connect = _on_connect
mqttc.on_message = _on_message
mqttc.reconnect_delay_set(1, 30)


async def deliver(dev: str, text: str):
    ws = device_ws.get(dev)
    if ws:
        await ws.send_text(text)
    else:
        mqttc.publish(f"{TOPIC_ROOT}/{dev}/cmd", text, qos=1)


async def send_command(dev: str, body: dict) -> dict:
    cmd_id = uuid.uuid4().hex[:8]
    text = json.dumps({"id": cmd_id, **body}, ensure_ascii=False)
    fut = loop.create_future()
    pending[cmd_id] = fut
    try:
        for attempt in range(1, ACK_RETRIES + 1):
            t0 = time.perf_counter()
            try:
                await deliver(dev, text)
                ack = await asyncio.wait_for(asyncio.shield(fut), ACK_TIMEOUT)
                ack["rtt_ms"] = round((time.perf_counter() - t0) * 1000)
                return ack
            except asyncio.TimeoutError:
                await event(dev, "warning", f"нет подтверждения «{body.get('cmd')}», попытка {attempt}/{ACK_RETRIES}")
            except Exception as e:
                device_ws.pop(dev, None)
                await event(dev, "error", f"ошибка отправки: {e}")
                await asyncio.sleep(ACK_TIMEOUT)
        await event(dev, "error", f"команда «{body.get('cmd')}» не доставлена")
        raise HTTPException(504, "Устройство не подтвердило команду")
    finally:
        pending.pop(cmd_id, None)


async def watchdog():
    tick = 0
    while True:
        await asyncio.sleep(2)
        now = time.time()
        for d in db.all("SELECT id, last_seen FROM devices WHERE online=1"):
            if d["last_seen"] and now - d["last_seen"] > OFFLINE_AFTER:
                await set_online(d["id"], False)
        tick += 1
        if tick % 60 == 0:
            db.run("DELETE FROM telemetry WHERE ts < ?", (now - 86400,))


@asynccontextmanager
async def lifespan(app: FastAPI):
    global loop
    loop = asyncio.get_running_loop()
    try:
        mqttc.connect_async(MQTT_HOST, MQTT_PORT, keepalive=30)
        mqttc.loop_start()
    except Exception as e:
        log.warning("MQTT недоступен: %s", e)
    task = asyncio.create_task(watchdog())
    yield
    task.cancel()
    mqttc.loop_stop()


app = FastAPI(title="RPi <-> Drone interface", lifespan=lifespan)
app.mount("/firmware", StaticFiles(directory=FIRMWARE_DIR), name="firmware")


def auth(x_api_key: str = Header(default="")):
    if not hmac.compare_digest(x_api_key.encode('utf-8'), API_KEY.encode('utf-8')):
        raise HTTPException(401, "Неверный API-ключ")


class Command(BaseModel):
    cmd: str = Field(pattern="^(set|toggle|get|ping|fly_to|return)$")
    target: Optional[str] = None
    value: Optional[int] = None
    address: Optional[str] = None
    lat: Optional[float] = None
    lon: Optional[float] = None


def get_device(dev: str) -> dict:
    rows = db.all("SELECT * FROM devices WHERE id=?", (dev,))
    if not rows:
        raise HTTPException(404, "Устройство не найдено")
    return device_row(rows[0])


@app.get("/api/devices", dependencies=[Depends(auth)])
def list_devices():
    return [device_row(d) for d in db.all("SELECT * FROM devices ORDER BY id")]


@app.get("/api/events", dependencies=[Depends(auth)])
def events(limit: int = Query(100, ge=1, le=500)):
    return db.all("SELECT ts, dev, level, msg FROM events ORDER BY id DESC LIMIT ?", (limit,))


@app.post("/api/devices/{dev}/command", dependencies=[Depends(auth)])
async def command(dev: str, body: Command):
    if not get_device(dev)["online"]:
        raise HTTPException(409, "Устройство офлайн")
    return await send_command(dev, body.model_dump(exclude_none=True))


@app.websocket("/ws/device/{dev}")
async def ws_device(ws: WebSocket, dev: str, token: str = Query("")):
    expected_token = DEVICE_TOKENS.get(dev)
    if not expected_token or not hmac.compare_digest(token.encode('utf-8'), expected_token.encode('utf-8')):
        await ws.close(code=4403)
        log.warning(f"Попытка подключения устройства {dev} с неверным токеном")
        return
    
    await ws.accept()
    device_ws[dev] = ws
    log.info(f"Дрон {dev} успешно подключен по WebSocket!")
    try:
        while True:
            try:
                msg = json.loads(await ws.receive_text())
            except ValueError:
                continue
            if isinstance(msg, dict):
                await on_device_message(dev, msg.get("ch", ""), msg.get("data", {}))
    except WebSocketDisconnect:
        pass
    finally:
        if device_ws.get(dev) is ws:
            del device_ws[dev]
            await set_online(dev, False)


@app.websocket("/ws/client")
async def ws_client(ws: WebSocket, token: str = Query("")):
    if not hmac.compare_digest(token.encode('utf-8'), API_KEY.encode('utf-8')):
        await ws.close(code=4401)
        return
    await ws.accept()
    client_ws.add(ws)
    log.info("Оператор (Android) успешно подключен по WebSocket!")
    try:
        while True:
            await ws.receive_text()
    except WebSocketDisconnect:
        pass
    finally:
        client_ws.discard(ws)


@app.get("/", response_class=HTMLResponse)
def index():
    return """
    <html>
        <body style="font-family: sans-serif; padding: 20px;">
            <h2>Сервер управления БПЛА работает!</h2>
            <p>Ожидание подключения дронов и операторов...</p>
        </body>
    </html>
    """


if __name__ == "__main__":
    uvicorn.run(app, host="0.0.0.0", port=HTTP_PORT)