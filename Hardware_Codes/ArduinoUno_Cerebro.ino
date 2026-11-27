#include <SoftwareSerial.h>

SoftwareSerial moduloWiFi(2, 3); // RX, TX

const int pinSensor = 4;
const int pinBuzzer = 5;
bool sistemaArmado = false;
bool altaSensibilidad = false;

void setup() {
  Serial.begin(9600);
  moduloWiFi.begin(9600);

  pinMode(pinSensor, INPUT_PULLUP);
  pinMode(pinBuzzer, OUTPUT);
  digitalWrite(pinBuzzer, LOW);

  Serial.println("Arduino Uno Iniciado. Esperando al modulo Wi-Fi...");
}

void loop() {
  if (moduloWiFi.available()) {
    char comando = moduloWiFi.read();
    if (comando == 'A') {
      sistemaArmado = true;
      Serial.println("Sistema ARMADO desde la App");
    }
    else if (comando == 'D') {
      sistemaArmado = false;
      digitalWrite(pinBuzzer, LOW);
      Serial.println("Sistema DESARMADO desde la App");
    }
    else if (comando == 'S') {
      altaSensibilidad = true;
      Serial.println("Modo ALTA SENSIBILIDAD activado");
    }
    else if (comando == 'N') {
      altaSensibilidad = false;
      Serial.println("Modo SENSIBILIDAD NORMAL activado");
    }
  }

  if (sistemaArmado) {
    int estadoSensor = digitalRead(pinSensor);
    if (estadoSensor == HIGH) {
      Serial.println("ALERTA: Movimiento fisico detectado.");
      digitalWrite(pinBuzzer, HIGH);
      moduloWiFi.print("M");
      delay(altaSensibilidad ? 350 : 1000);
    }
  }
}
