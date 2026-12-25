#include <WiFi.h>
#include <WebSocketsClient.h>
#include <ArduinoJson.h>
#include <ESP32Servo.h>
#include <time.h>
const char* WIFI_SSID = "Wokwi-GUEST";
const char* WIFI_PASS = "";
const char* SERVER_HOST = "difference-hats-paying-offers.trycloudflare.com"; 
const uint16_t WS_PORT = 443; 
const char* DEVICE_ID = "drone-alpha-01";
const char* DEVICE_TOKEN = "token-01";
const int PIN_SERVO = 13;
const int PIN_LED = 26;
const int PIN_BTN = 4;
const int PIN_WEIGHT = 34;
const float MAX_WEIGHT = 1.0; 
Servo dropServo;
WebSocketsClient webSocket;
unsigned long lastTelemetry = 0;
String lastCmdId = "";
String lastAckJson = "";
float battery = 100.0;
float altitude = 0.0;
bool packageLoaded = true;
bool isFlying = false;
float packageWeight = 0.0;
float latitude = 55.7558;
float longitude = 37.6173;
float targetLat = 55.7558;
float targetLon = 37.6173;
void sendTelemetry() {
  JsonDocument doc;
  doc["ch"] = "telemetry";
  JsonObject data = doc.createNestedObject("data");
  data["fw"] = "drone-v2.2";
  data["temp"] = 35.5;             
  data["hum"] = battery;           
  data["pot"] = (int)altitude;     
  data["rssi"] = WiFi.RSSI();
  data["btn"] = (digitalRead(PIN_BTN) == LOW);
  data["led"] = isFlying;          
  data["relay"] = packageLoaded;   
  data["weight"] = packageWeight;
  data["lat"] = latitude;
  data["lon"] = longitude;
  String output;
  serializeJson(doc, output);
  webSocket.sendTXT(output);
}
void webSocketEvent(WStype_t type, uint8_t * payload, size_t length) {
  switch(type) {
    case WStype_DISCONNECTED:
      Serial.println("[WS] Отключено");
      break;
    case WStype_CONNECTED:
      Serial.println("[WS] Подключено к серверу!");
      break;
    case WStype_TEXT: {
      Serial.printf("[WS] Команда: %s\n", payload);
      
      JsonDocument doc;
      DeserializationError error = deserializeJson(doc, payload);
      if (error) return;
      
      String cmd = doc["cmd"] | "";
      String target = doc["target"] | "";
      String cmdId = doc["id"] | "";
      if (cmdId == lastCmdId && cmdId != "") {
        Serial.println("Дубликат команды! Отправляем старый ответ.");
        webSocket.sendTXT(lastAckJson);
        return; 
      }
      bool ok = true;
      String errMsg = "Неизвестная команда"; 
      if (cmd == "set" && target == "takeoff") {
        if (packageWeight > MAX_WEIGHT) {
          ok = false; errMsg = "Перегруз (вес > 1 кг)";
        } else {
          isFlying = true; digitalWrite(PIN_LED, HIGH); ok = true;
        }
      } 
      else if (cmd == "set" && target == "land") {
        isFlying = false; targetLat = latitude; targetLon = longitude;
        digitalWrite(PIN_LED, LOW); ok = true;
      }
      else if (cmd == "set" && target == "drop") {
        if (packageLoaded) {
          dropServo.write(90); packageLoaded = false;
          Serial.println("Груз сброшен!"); ok = true;
        } else {
          ok = false; errMsg = "Груза уже нет на борту";
        }
      }
      else if (cmd == "set" && target == "return") {
        isFlying = true; digitalWrite(PIN_LED, HIGH);
        targetLat = 55.7558; targetLon = 37.6173; ok = true;
      }
      else if (cmd == "fly_to") {
        if (packageWeight > MAX_WEIGHT) {
           ok = false; errMsg = "Перегруз для полета";
        } else {
           isFlying = true; digitalWrite(PIN_LED, HIGH);
           targetLat = doc["lat"] | 55.7600; targetLon = doc["lon"] | 37.6200; ok = true;
        }
      }
      JsonDocument ackDoc;
      ackDoc["ch"] = "ack";
      JsonObject ackData = ackDoc.createNestedObject("data");
      ackData["id"] = cmdId;
      ackData["dev"] = DEVICE_ID;
      ackData["ok"] = ok;
      if (!ok) ackData["err"] = errMsg;
      ackData["led"] = isFlying;
      ackData["relay"] = packageLoaded;
      String output;
      serializeJson(ackDoc, output);
      lastCmdId = cmdId;
      lastAckJson = output;
      webSocket.sendTXT(output);
      break;
    }
  }
}
void setup() {
  Serial.begin(115200);
  pinMode(PIN_LED, OUTPUT);
  pinMode(PIN_BTN, INPUT_PULLUP);
  pinMode(PIN_WEIGHT, INPUT);
  dropServo.attach(PIN_SERVO);
  dropServo.write(0);
  WiFi.begin(WIFI_SSID, WIFI_PASS);
  while (WiFi.status() != WL_CONNECTED) { delay(500); Serial.print("."); }
  Serial.println("\nWi-Fi OK!");
  configTime(0, 0, "pool.ntp.org", "time.nist.gov");
  time_t now = time(nullptr);
  while (now < 8 * 3600 * 2) { delay(500); Serial.print("."); now = time(nullptr); }
  String path = String("/ws/device/") + DEVICE_ID + "?token=" + DEVICE_TOKEN;
  webSocket.beginSSL(SERVER_HOST, WS_PORT, path, "");
  webSocket.onEvent(webSocketEvent);
  webSocket.setReconnectInterval(5000);
}
void loop() {
  webSocket.loop();
  int rawWeight = analogRead(PIN_WEIGHT);
  packageWeight = (rawWeight / 4095.0) * 2.0; 
  if (!packageLoaded) packageWeight = 0.0; 
  if (isFlying) {
    float drainRate = 0.1 + (packageWeight * 0.4); 
    battery -= drainRate;
    if (battery < 0) battery = 0;
    if (abs(latitude - targetLat) > 0.0001) latitude += (targetLat > latitude) ? 0.0001 : -0.0001;
    if (abs(longitude - targetLon) > 0.0001) longitude += (targetLon > longitude) ? 0.0001 : -0.0001;
    if (altitude < 50.0) altitude += 1.0;
  } else {
    altitude = 0.0;
  }
  if (millis() - lastTelemetry > 2000) {
    lastTelemetry = millis();
    sendTelemetry();
  }
  static bool lastBtnState = false;
  bool btnState = (digitalRead(PIN_BTN) == LOW);
  if (btnState && !lastBtnState) {
    if (packageLoaded) {
      dropServo.write(90); packageLoaded = false;
      Serial.println("Груз сброшен вручную!");
      sendTelemetry(); 
    }
  }
  lastBtnState = btnState;
}