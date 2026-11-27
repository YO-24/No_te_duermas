package com.example.myapplication

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.telephony.SmsManager
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.firebase.database.FirebaseDatabase
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ==========================================
// PERSISTENCIA LOCAL DE CONFIGURACIÓN E HISTORIAL
// ==========================================
object PreferenciasMochila {
    private const val PREFS_NAME = "config_mochila_v4"
    private const val KEY_ALIAS = "alias_mochila"
    private const val KEY_MODO_ARMADO = "modo_armado"
    private const val KEY_SMS_PLANTILLA = "sms_plantilla"
    private const val KEY_TONO_URI = "tono_uri"
    private const val KEY_TONO_NOMBRE = "tono_nombre"
    private const val KEY_SONIDO_ACTIVO = "sonido_activo"
    private const val KEY_HISTORIAL = "historial_eventos"
    private const val SEPARADOR = "|||"

    const val PLANTILLA_DEFECTO = "ALERTA NO te duermas!: Se detectó movimiento en {mochila}."

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun obtenerAlias(context: Context): String =
        prefs(context).getString(KEY_ALIAS, "Mochila Principal") ?: "Mochila Principal"

    fun guardarAlias(context: Context, alias: String) {
        prefs(context).edit().putString(KEY_ALIAS, alias.trim().ifBlank { "Mochila Principal" }).apply()
    }

    fun obtenerModoArmado(context: Context): String =
        prefs(context).getString(KEY_MODO_ARMADO, "normal") ?: "normal"

    fun guardarModoArmado(context: Context, modo: String) {
        prefs(context).edit().putString(KEY_MODO_ARMADO, modo).apply()
    }

    fun obtenerPlantillaSms(context: Context): String =
        prefs(context).getString(KEY_SMS_PLANTILLA, PLANTILLA_DEFECTO) ?: PLANTILLA_DEFECTO

    fun guardarPlantillaSms(context: Context, plantilla: String) {
        prefs(context).edit().putString(KEY_SMS_PLANTILLA, plantilla.trim().ifBlank { PLANTILLA_DEFECTO }).apply()
    }

    fun obtenerUriTono(context: Context): Uri? {
        val str = prefs(context).getString(KEY_TONO_URI, null) ?: return null
        return try {
            Uri.parse(str)
        } catch (_: Exception) {
            null
        }
    }

    fun obtenerNombreTono(context: Context): String =
        prefs(context).getString(KEY_TONO_NOMBRE, "Alarma por defecto del sistema") ?: "Alarma por defecto del sistema"

    fun guardarTono(context: Context, uri: Uri?, nombre: String) {
        prefs(context).edit()
            .putString(KEY_TONO_URI, uri?.toString())
            .putString(KEY_TONO_NOMBRE, nombre)
            .apply()
    }

    fun esSonidoLocalActivo(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SONIDO_ACTIVO, true)

    fun guardarSonidoLocalActivo(context: Context, activo: Boolean) {
        prefs(context).edit().putBoolean(KEY_SONIDO_ACTIVO, activo).apply()
    }

    fun obtenerHistorial(context: Context): List<String> {
        val raw = prefs(context).getString(KEY_HISTORIAL, "") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.split(SEPARADOR).filter { it.isNotBlank() }
    }

    fun agregarEventoHistorial(context: Context, texto: String): List<String> {
        val fechaHora = SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault()).format(Date())
        val entrada = "$fechaHora - $texto"
        val actual = obtenerHistorial(context).toMutableList()
        if (actual.firstOrNull() == entrada) return actual
        actual.add(0, entrada)
        val recortado = actual.take(30)
        prefs(context).edit().putString(KEY_HISTORIAL, recortado.joinToString(SEPARADOR)).apply()
        return recortado
    }

    fun limpiarHistorial(context: Context) {
        prefs(context).edit().remove(KEY_HISTORIAL).apply()
    }
}

// ==========================================
// COMPONENTE VISUAL: BOMBA "NO TE DUERMAS!"
// ==========================================
@Composable
fun IconoBombaExplotando(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(105.dp)) {
        val w = size.width
        val h = size.height
        val centroBomba = Offset(w * 0.48f, h * 0.62f)
        val radioBomba = w * 0.32f

        drawCircle(color = Color(0xFF212121), radius = radioBomba, center = centroBomba)
        drawCircle(
            color = Color(0xFF616161),
            radius = radioBomba * 0.22f,
            center = Offset(centroBomba.x - radioBomba * 0.35f, centroBomba.y - radioBomba * 0.35f)
        )
        drawRect(
            color = Color(0xFF424242),
            topLeft = Offset(centroBomba.x - radioBomba * 0.25f, centroBomba.y - radioBomba - 12f),
            size = Size(radioBomba * 0.5f, 18f)
        )
        val pathMecha = Path().apply {
            moveTo(centroBomba.x, centroBomba.y - radioBomba - 12f)
            quadraticTo(w * 0.55f, h * 0.15f, w * 0.75f, h * 0.22f)
        }
        drawPath(
            path = pathMecha,
            color = Color(0xFF8D6E63),
            style = Stroke(width = 7f, cap = StrokeCap.Round)
        )
        val centroChispa = Offset(w * 0.75f, h * 0.22f)
        drawCircle(color = Color(0xFFFF3D00), radius = 16f, center = centroChispa)
        drawCircle(color = Color(0xFFFFEA00), radius = 9f, center = centroChispa)

        val rayos = listOf(
            Pair(Offset(-22f, -22f), Offset(22f, 22f)),
            Pair(Offset(-22f, 22f), Offset(22f, -22f)),
            Pair(Offset(0f, -28f), Offset(0f, 28f)),
            Pair(Offset(-28f, 0f), Offset(28f, 0f))
        )
        rayos.forEach { (inicio, fin) ->
            drawLine(
                color = Color(0xFFFF6D00),
                start = centroChispa + inicio,
                end = centroChispa + fin,
                strokeWidth = 5f,
                cap = StrokeCap.Round
            )
        }
    }
}

// ==========================================
// CONTROLADOR DE AUDIO LOCAL (CANAL ALARMA)
// ==========================================
object AlarmaAudioPlayer {
    private var mediaPlayer: MediaPlayer? = null

    fun estaSonando(): Boolean {
        return try {
            mediaPlayer?.isPlaying == true
        } catch (_: Exception) {
            false
        }
    }

    fun iniciarAlarma(context: Context, uriPersonalizado: Uri? = PreferenciasMochila.obtenerUriTono(context)) {
        if (estaSonando()) return
        detenerAlarma()
        val appCtx = context.applicationContext
        val uriDefecto = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

        try {
            reproducirConUri(appCtx, uriPersonalizado ?: uriDefecto)
        } catch (_: Exception) {
            // Respaldo automático al tono por defecto si el archivo local ya no existe
            try {
                reproducirConUri(appCtx, uriDefecto)
            } catch (e: Exception) {
                Toast.makeText(appCtx, "No se pudo reproducir el tono: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun reproducirConUri(context: Context, uri: Uri) {
        mediaPlayer = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            setDataSource(context, uri)
            isLooping = true
            prepare()
            start()
        }
    }

    fun detenerAlarma() {
        try {
            mediaPlayer?.let {
                if (it.isPlaying) it.stop()
                it.release()
            }
        } catch (_: Exception) {
        } finally {
            mediaPlayer = null
        }
    }
}

// ==========================================
// EMERGENCIAS: SMS PERSONALIZADO, MARCACIÓN Y GPS
// ==========================================
object EmergenciaHelper {

    fun abrirMarcadorAutoridad(context: Context, numero: String) {
        val limpio = numero.ifBlank { "133" }
        val intent = Intent(Intent.ACTION_DIAL).apply {
            data = Uri.parse("tel:$limpio")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun abrirEnGoogleMaps(context: Context, lat: Double, lng: Double) {
        val uriMaps = Uri.parse("geo:$lat,$lng?q=$lat,$lng(Alerta+NO+te+duermas)")
        val intentMaps = Intent(Intent.ACTION_VIEW, uriMaps).apply {
            setPackage("com.google.android.apps.maps")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intentMaps)
        } catch (_: Exception) {
            val webIntent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://maps.google.com/?q=$lat,$lng")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(webIntent)
        }
    }

    fun construirTextoSms(context: Context, lat: Double?, lng: Double?): String {
        val alias = PreferenciasMochila.obtenerAlias(context)
        val plantilla = PreferenciasMochila.obtenerPlantillaSms(context)
        val cuerpo = plantilla.replace("{mochila}", alias)
        val ubicacionTexto = if (lat != null && lng != null) {
            " Ubicación: https://maps.google.com/?q=$lat,$lng"
        } else {
            " Ubicación GPS en proceso."
        }
        return "$cuerpo$ubicacionTexto"
    }

    fun enviarSmsEmergencia(context: Context, telefono: String, lat: Double?, lng: Double?) {
        if (telefono.isBlank()) return
        val tienePermiso = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.SEND_SMS
        ) == PackageManager.PERMISSION_GRANTED

        if (!tienePermiso) return

        val mensaje = construirTextoSms(context, lat, lng)

        try {
            val smsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(SmsManager::class.java)
            } else {
                @Suppress("DEPRECATION")
                SmsManager.getDefault()
            }
            val partes = smsManager.divideMessage(mensaje)
            if (partes.size > 1) {
                smsManager.sendMultipartTextMessage(telefono.trim(), null, partes, null, null)
            } else {
                smsManager.sendTextMessage(telefono.trim(), null, mensaje, null, null)
            }
        } catch (_: Exception) {
        }
    }

    @SuppressLint("MissingPermission")
    fun sondearUbicacionYSubir(
        context: Context,
        guardarEnRuta: Boolean = false,
        onUbicacionObtenida: (Double?, Double?) -> Unit
    ) {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

        if (!fine && !coarse) {
            onUbicacionObtenida(null, null)
            return
        }

        val client = LocationServices.getFusedLocationProviderClient(context.applicationContext)
        client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
            .addOnSuccessListener { location ->
                if (location != null) {
                    subirGpsFirebase(location.latitude, location.longitude, guardarEnRuta)
                    onUbicacionObtenida(location.latitude, location.longitude)
                } else {
                    client.lastLocation.addOnSuccessListener { lastLoc ->
                        if (lastLoc != null) {
                            subirGpsFirebase(lastLoc.latitude, lastLoc.longitude, guardarEnRuta)
                            onUbicacionObtenida(lastLoc.latitude, lastLoc.longitude)
                        } else {
                            onUbicacionObtenida(null, null)
                        }
                    }.addOnFailureListener {
                        onUbicacionObtenida(null, null)
                    }
                }
            }
            .addOnFailureListener {
                onUbicacionObtenida(null, null)
            }
    }

    private fun subirGpsFirebase(lat: Double, lng: Double, guardarEnRuta: Boolean) {
        val hora = SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault()).format(Date())
        val db = FirebaseDatabase.getInstance().reference.child("mochila_01")
        val datos = mapOf(
            "lat" to lat,
            "lng" to lng,
            "ultima_actualizacion" to hora
        )
        db.child("ubicacion").setValue(datos)
        if (guardarEnRuta) {
            db.child("ruta_alerta").push().setValue(datos)
        }
    }
}
