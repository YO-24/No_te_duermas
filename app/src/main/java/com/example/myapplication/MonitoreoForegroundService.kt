package com.example.myapplication

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener

class MonitoreoForegroundService : Service() {

    companion object {
        private const val CANAL_MONITOREO = "canal_monitoreo_iot"
        private const val CANAL_ALERTA = "canal_alerta_critica"
        private const val NOTIF_ID_MONITOREO = 1001
        private const val NOTIF_ID_ALERTA = 1002

        const val ACCION_INICIAR = "com.example.myapplication.INICIAR_MONITOREO"
        const val ACCION_DETENER = "com.example.myapplication.DETENER_MONITOREO"
        const val ACCION_SILENCIAR = "com.example.myapplication.SILENCIAR_ALARMA"

        @Volatile
        var estaActivo: Boolean = false
            private set

        fun iniciar(context: Context) {
            val intent = Intent(context.applicationContext, MonitoreoForegroundService::class.java).apply {
                action = ACCION_INICIAR
            }
            ContextCompat.startForegroundService(context.applicationContext, intent)
        }

        fun detener(context: Context) {
            val intent = Intent(context.applicationContext, MonitoreoForegroundService::class.java).apply {
                action = ACCION_DETENER
            }
            context.applicationContext.startService(intent)
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var listenerFirebase: ValueEventListener? = null
    private var alertaEnCurso = false
    private var ciclosGpsRestantes = 0

    private val rastreoGpsRunnable = object : Runnable {
        override fun run() {
            if (!alertaEnCurso || ciclosGpsRestantes <= 0) return
            ciclosGpsRestantes -= 1
            EmergenciaHelper.sondearUbicacionYSubir(applicationContext, guardarEnRuta = true) { lat, lng ->
                if (lat != null && lng != null) {
                    PreferenciasMochila.agregarEventoHistorial(
                        applicationContext,
                        "Rastreo GPS continuo: ${"%.5f".format(lat)}, ${"%.5f".format(lng)}"
                    )
                }
            }
            if (ciclosGpsRestantes > 0) {
                handler.postDelayed(this, 15_000L)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        crearCanalesNotificacion()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACCION_DETENER -> {
                detenerRastreoYListener()
                estaActivo = false
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                } else {
                    @Suppress("DEPRECATION")
                    stopForeground(true)
                }
                stopSelf()
                return START_NOT_STICKY
            }
            ACCION_SILENCIAR -> {
                AlarmaAudioPlayer.detenerAlarma()
                val nm = getSystemService(NotificationManager::class.java)
                nm.cancel(NOTIF_ID_ALERTA)
                PreferenciasMochila.agregarEventoHistorial(
                    applicationContext,
                    "Alarma silenciada desde notificación"
                )
            }
            else -> {
                val notif = construirNotificacionPersistente(
                    titulo = "NO te duermas! • Monitoreo activo",
                    texto = "Protegiendo ${PreferenciasMochila.obtenerAlias(this)} incluso con pantalla bloqueada"
                )
                iniciarEnPrimerPlano(notif)
                estaActivo = true
                suscribirFirebase()
            }
        }
        return START_STICKY
    }

    private fun iniciarEnPrimerPlano(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIF_ID_MONITOREO,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(NOTIF_ID_MONITOREO, notification)
        }
    }

    private fun suscribirFirebase() {
        if (listenerFirebase != null) return
        val ref = FirebaseDatabase.getInstance().reference.child("mochila_01")
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val armada = snapshot.child("estado_alarma").getValue(Boolean::class.java) ?: false
                val mov = snapshot.child("movimiento_detectado").getValue(Boolean::class.java) ?: false

                val rest = snapshot.child("restricciones")
                val contactosActivos = rest.child("contactos_activos").getValue(Boolean::class.java) ?: true
                val smsAuto = rest.child("sms_automatico").getValue(Boolean::class.java) ?: true
                val gpsAuto = rest.child("gps_activo").getValue(Boolean::class.java) ?: true
                val nombreFamiliar = rest.child("nombre_familiar").getValue(String::class.java) ?: "Familiar"
                val telFamiliar = rest.child("contacto_familiar").getValue(String::class.java) ?: ""

                if (armada && mov && !alertaEnCurso) {
                    alertaEnCurso = true
                    PreferenciasMochila.agregarEventoHistorial(
                        applicationContext,
                        "¡ALERTA! Movimiento detectado (segundo plano activo)"
                    )

                    mostrarNotificacionEmergencia()

                    if (PreferenciasMochila.esSonidoLocalActivo(applicationContext)) {
                        AlarmaAudioPlayer.iniciarAlarma(applicationContext)
                    }

                    if (gpsAuto) {
                        EmergenciaHelper.sondearUbicacionYSubir(applicationContext, guardarEnRuta = true) { lat, lng ->
                            if (lat != null && lng != null) {
                                PreferenciasMochila.agregarEventoHistorial(
                                    applicationContext,
                                    "GPS inicial registrado (${"%.4f".format(lat)}, ${"%.4f".format(lng)})"
                                )
                            }
                            if (contactosActivos && smsAuto && telFamiliar.isNotBlank()) {
                                EmergenciaHelper.enviarSmsEmergencia(applicationContext, telFamiliar, lat, lng)
                                PreferenciasMochila.agregarEventoHistorial(
                                    applicationContext,
                                    "SMS automático enviado a $nombreFamiliar"
                                )
                            }
                        }
                        // Rastreo continuo cada 15s por hasta 3 minutos (12 puntos)
                        ciclosGpsRestantes = 11
                        handler.removeCallbacks(rastreoGpsRunnable)
                        handler.postDelayed(rastreoGpsRunnable, 15_000L)
                    } else if (contactosActivos && smsAuto && telFamiliar.isNotBlank()) {
                        EmergenciaHelper.enviarSmsEmergencia(applicationContext, telFamiliar, null, null)
                        PreferenciasMochila.agregarEventoHistorial(
                            applicationContext,
                            "SMS automático enviado a $nombreFamiliar"
                        )
                    }
                } else if (!armada || !mov) {
                    if (alertaEnCurso) {
                        alertaEnCurso = false
                        ciclosGpsRestantes = 0
                        handler.removeCallbacks(rastreoGpsRunnable)
                        AlarmaAudioPlayer.detenerAlarma()
                        val nm = getSystemService(NotificationManager::class.java)
                        nm.cancel(NOTIF_ID_ALERTA)
                    }
                    if (!armada) {
                        // Si la alarma se desarmó, cerramos el servicio en primer plano para ahorrar batería
                        detenerRastreoYListener()
                        estaActivo = false
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                            stopForeground(STOP_FOREGROUND_REMOVE)
                        } else {
                            @Suppress("DEPRECATION")
                            stopForeground(true)
                        }
                        stopSelf()
                    }
                }
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        listenerFirebase = listener
        ref.addValueEventListener(listener)
    }

    private fun detenerRastreoYListener() {
        alertaEnCurso = false
        ciclosGpsRestantes = 0
        handler.removeCallbacks(rastreoGpsRunnable)
        listenerFirebase?.let {
            FirebaseDatabase.getInstance().reference.child("mochila_01").removeEventListener(it)
        }
        listenerFirebase = null
    }

    private fun crearCanalesNotificacion() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val canalServicio = NotificationChannel(
                CANAL_MONITOREO,
                "Monitoreo de Mochila",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Mantiene activa la vigilancia de la mochila con pantalla bloqueada"
            }
            val canalAlerta = NotificationChannel(
                CANAL_ALERTA,
                "Alertas Críticas Antirrobo",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notificaciones urgentes cuando se detecta movimiento en la mochila"
                enableVibration(true)
            }
            nm.createNotificationChannel(canalServicio)
            nm.createNotificationChannel(canalAlerta)
        }
    }

    private fun construirNotificacionPersistente(titulo: String, texto: String): Notification {
        val abrirAppIntent = Intent(this, MainActivity::class.java)
        val pendingAbrir = PendingIntent.getActivity(
            this,
            0,
            abrirAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CANAL_MONITOREO)
            .setContentTitle(titulo)
            .setContentText(texto)
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setContentIntent(pendingAbrir)
            .setOngoing(true)
            .build()
    }

    private fun mostrarNotificacionEmergencia() {
        val abrirAppIntent = Intent(this, MainActivity::class.java)
        val pendingAbrir = PendingIntent.getActivity(
            this,
            1,
            abrirAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val silenciarIntent = Intent(this, MonitoreoForegroundService::class.java).apply {
            action = ACCION_SILENCIAR
        }
        val pendingSilenciar = PendingIntent.getService(
            this,
            2,
            silenciarIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(this, CANAL_ALERTA)
            .setContentTitle("¡ALERTA ANTIRROBO! (${PreferenciasMochila.obtenerAlias(this)})")
            .setContentText("Se detectó movimiento. GPS continuo y aviso SMS activados.")
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(pendingAbrir)
            .addAction(android.R.drawable.ic_media_pause, "Silenciar", pendingSilenciar)
            .build()

        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID_ALERTA, notif)
    }

    override fun onDestroy() {
        detenerRastreoYListener()
        estaActivo = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
