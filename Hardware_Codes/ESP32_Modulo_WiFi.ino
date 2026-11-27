#include <WiFi.h>
#include <FirebaseESP32.h>

#define WIFI_SSID "TU_RED_WIFI"
#define WIFI_PASSWORD "TU_CLAVE_WIFI"
#define FIREBASE_HOST "URL_DE_TU_BASE_DE_DATOS.firebaseio.com"
#define FIREBASE_AUTH "SECRETO_DE_LA_BASE_DE_DATOS"

FirebaseData firebaseData;
bool estadoAnteriorAlarma = false;
String sensibilidadAnterior = "normal";

void setup() {
  Serial.begin(9600);
  WiFi.begin(WIFI_SSID, WIFI_PASSWORD);
  while (WiFi.status() != WL_CONNECTED) {
    delay(500);
  }
  Firebase.begin(FIREBASE_HOST, FIREBASE_AUTH);
  Firebase.reconnectWiFi(true);
}

void loop() {
  if (Firebase.getBool(firebaseData, "/mochila_01/estado_alarma")) {
    bool estadoActual = firebaseData.boolData();
    if (estadoActual != estadoAnteriorAlarma) {
      if (estadoActual) {
        Serial.print('A');
      } else {
        Serial.print('D');
        Firebase.setBool(firebaseData, "/mochila_01/movimiento_detectado", false);
      }
      estadoAnteriorAlarma = estadoActual;
    }
  }

  if (Firebase.getString(firebaseData, "/mochila_01/sensibilidad")) {
    String sensActual = firebaseData.stringData();
    if (sensActual != sensibilidadAnterior && sensActual.length() > 0) {
      Serial.print(sensActual == "alta" ? 'S' : 'N');
      sensibilidadAnterior = sensActual;
    }
  }

  if (Serial.available()) {
    char mensajeArduino = Serial.read();
    if (mensajeArduino == 'M') {
      Firebase.setBool(firebaseData, "/mochila_01/movimiento_detectado", true);
    }
  }
  delay(200);
}
