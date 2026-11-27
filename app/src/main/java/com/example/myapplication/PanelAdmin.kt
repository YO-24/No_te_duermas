package com.example.myapplication

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PanelAdmin(navController: NavController) {
    val context = LocalContext.current
    val database = FirebaseDatabase.getInstance().reference
    val auth = FirebaseAuth.getInstance()

    // Estado hardware IoT
    var estadoMochila1 by remember { mutableStateOf(false) }
    var alertaMochila1 by remember { mutableStateOf(false) }

    // Ubicación GPS recibida desde el dispositivo vinculado
    var latitud by remember { mutableStateOf<Double?>(null) }
    var longitud by remember { mutableStateOf<Double?>(null) }
    var horaGps by remember { mutableStateOf("Sin reportes aún") }

    // Controles de restricción del Tutor
    var bloquearDesarmado by remember { mutableStateOf(false) }
    var bloquearContacto by remember { mutableStateOf(false) }
    var contactosActivos by remember { mutableStateOf(true) }
    var smsAutomatico by remember { mutableStateOf(true) }
    var gpsActivo by remember { mutableStateOf(true) }
    var nombreFamiliar by remember { mutableStateOf("Familiar") }
    var contactoFamiliar by remember { mutableStateOf("") }
    var nombreAutoridad by remember { mutableStateOf("Carabineros") }
    var numeroAutoridad by remember { mutableStateOf("133") }

    // Lista de usuarios RBAC y bitácora
    val listaUsuarios = remember { mutableStateListOf<Triple<String, String, String>>() }
    val logsAuditoria = remember { mutableStateListOf<String>() }

    fun agregarLog(evento: String) {
        val hora = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        logsAuditoria.add(0, "[$hora] $evento")
        if (logsAuditoria.size > 10) logsAuditoria.removeLast()
    }

    LaunchedEffect(Unit) {
        database.child("mochila_01").addValueEventListener(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val armada = snapshot.child("estado_alarma").getValue(Boolean::class.java) ?: false
                val mov = snapshot.child("movimiento_detectado").getValue(Boolean::class.java) ?: false
                if (mov && !alertaMochila1) {
                    agregarLog("ALERTA CRÍTICA: Movimiento detectado en mochila_01")
                }
                estadoMochila1 = armada
                alertaMochila1 = mov

                val ubic = snapshot.child("ubicacion")
                latitud = ubic.child("lat").getValue(Double::class.java)
                longitud = ubic.child("lng").getValue(Double::class.java)
                horaGps = ubic.child("ultima_actualizacion").getValue(String::class.java) ?: "Sin reportes aún"

                val rest = snapshot.child("restricciones")
                bloquearDesarmado = rest.child("bloquear_desarmado").getValue(Boolean::class.java) ?: false
                bloquearContacto = rest.child("bloquear_contacto").getValue(Boolean::class.java) ?: false
                contactosActivos = rest.child("contactos_activos").getValue(Boolean::class.java) ?: true
                smsAutomatico = rest.child("sms_automatico").getValue(Boolean::class.java) ?: true
                gpsActivo = rest.child("gps_activo").getValue(Boolean::class.java) ?: true
                nombreFamiliar = rest.child("nombre_familiar").getValue(String::class.java) ?: "Familiar"
                contactoFamiliar = rest.child("contacto_familiar").getValue(String::class.java) ?: ""
                nombreAutoridad = rest.child("nombre_autoridad").getValue(String::class.java) ?: "Carabineros"
                numeroAutoridad = rest.child("numero_autoridad").getValue(String::class.java) ?: "133"
            }

            override fun onCancelled(error: DatabaseError) {}
        })

        database.child("usuarios").addValueEventListener(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                listaUsuarios.clear()
                for (userSnap in snapshot.children) {
                    val uid = userSnap.key ?: continue
                    val emailUser = userSnap.child("email").getValue(String::class.java) ?: "UID: ${uid.take(6)}..."
                    val rolUser = userSnap.child("rol").getValue(String::class.java) ?: "usuario"
                    listaUsuarios.add(Triple(uid, emailUser, rolUser))
                }
            }

            override fun onCancelled(error: DatabaseError) {}
        })
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Panel de Tutor", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text(auth.currentUser?.email ?: "", color = Color.LightGray, fontSize = 11.sp)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = {
                        if (!navController.popBackStack()) {
                            navController.navigate("panel")
                        }
                    }) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Volver", tint = Color.White)
                    }
                },
                actions = {
                    IconButton(onClick = {
                        auth.signOut()
                        navController.navigate("login") { popUpTo(0) { inclusive = true } }
                    }) {
                        Icon(Icons.Default.ExitToApp, contentDescription = "Salir", tint = Color.White)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF212121))
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. SUPERVISIÓN DE HARDWARE
            Text("Supervisión de Mochila Vinculada", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            ElevatedCard(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.elevatedCardColors(
                    containerColor = if (alertaMochila1) Color(0xFFFFCDD2) else MaterialTheme.colorScheme.surface
                )
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Mochila 01 (Arduino + ESP32)", fontWeight = FontWeight.Bold)
                            Text(if (estadoMochila1) "Estado: ARMADA" else "Estado: DESARMADA", style = MaterialTheme.typography.bodySmall)
                            Text(
                                text = if (alertaMochila1) "¡ALERTA ACTIVA!" else "Sin novedades físicas",
                                color = if (alertaMochila1) Color.Red else Color(0xFF2E7D32),
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Button(
                            onClick = {
                                database.child("mochila_01").child("estado_alarma").setValue(false)
                                database.child("mochila_01").child("movimiento_detectado").setValue(false)
                                agregarLog("Tutor forzó apagado de mochila_01")
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB71C1C))
                        ) {
                            Text("Apagar Alarma", fontSize = 12.sp)
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                database.child("mochila_01").child("estado_alarma").setValue(true)
                                agregarLog("Tutor armó la alarma a distancia")
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Armar Remoto", fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                database.child("mochila_01").child("estado_alarma").setValue(true)
                                database.child("mochila_01").child("movimiento_detectado").setValue(true)
                                agregarLog("Simulación de alerta enviada a mochila_01")
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Probar Alerta", fontSize = 12.sp)
                        }
                    }
                }
            }

            // 2. SONDEO DE UBICACIÓN GPS
            Text("Sondeo de Ubicación GPS", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (latitud != null && longitud != null) {
                            "Lat: ${"%.5f".format(latitud)} | Lng: ${"%.5f".format(longitud)}"
                        } else {
                            "Esperando reporte GPS automático al dispararse la alarma"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text("Último reporte: $horaGps", style = MaterialTheme.typography.bodySmall, color = Color.Gray)

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                if (latitud != null && longitud != null) {
                                    EmergenciaHelper.abrirEnGoogleMaps(context, latitud!!, longitud!!)
                                } else {
                                    Toast.makeText(context, "Aún no hay coordenadas registradas", Toast.LENGTH_SHORT).show()
                                }
                            },
                            enabled = latitud != null && longitud != null,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.LocationOn, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Ver en Maps", fontSize = 12.sp)
                        }

                        Button(
                            onClick = { EmergenciaHelper.abrirMarcadorAutoridad(context, numeroAutoridad) },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1B5E20)),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Llamar $numeroAutoridad", fontSize = 12.sp)
                        }
                    }
                }
            }

            // 3. RESTRICCIONES Y CONTACTOS DE EMERGENCIA
            Text("Restricciones del Dispositivo Vinculado", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Impedir que el usuario apague/desarme alarma", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        Switch(
                            checked = bloquearDesarmado,
                            onCheckedChange = {
                                bloquearDesarmado = it
                                database.child("mochila_01").child("restricciones").child("bloquear_desarmado").setValue(it)
                                agregarLog("Restricción desarmado: $it")
                            }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Bloquear edición de contactos en Ajustes", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        Switch(
                            checked = bloquearContacto,
                            onCheckedChange = {
                                bloquearContacto = it
                                database.child("mochila_01").child("restricciones").child("bloquear_contacto").setValue(it)
                                agregarLog("Restricción edición contactos: $it")
                            }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Permitir contactos predeterminados", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        Switch(
                            checked = contactosActivos,
                            onCheckedChange = {
                                contactosActivos = it
                                database.child("mochila_01").child("restricciones").child("contactos_activos").setValue(it)
                            }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Envío automático de SMS al familiar", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        Switch(
                            checked = smsAutomatico,
                            onCheckedChange = {
                                smsAutomatico = it
                                database.child("mochila_01").child("restricciones").child("sms_automatico").setValue(it)
                            }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Sondeo GPS automático al saltar alarma", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        Switch(
                            checked = gpsActivo,
                            onCheckedChange = {
                                gpsActivo = it
                                database.child("mochila_01").child("restricciones").child("gps_activo").setValue(it)
                            }
                        )
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                    OutlinedTextField(
                        value = nombreFamiliar,
                        onValueChange = { nombreFamiliar = it },
                        label = { Text("Nombre del familiar") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = contactoFamiliar,
                        onValueChange = { contactoFamiliar = it },
                        label = { Text("Teléfono familiar (SMS)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = nombreAutoridad,
                        onValueChange = { nombreAutoridad = it },
                        label = { Text("Institución autoridad (ej. Carabineros, Guardia Civil)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = numeroAutoridad,
                        onValueChange = { numeroAutoridad = it },
                        label = { Text("Número autoridad (ej. 133, 062, 911)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            val ref = database.child("mochila_01").child("restricciones")
                            ref.child("nombre_familiar").setValue(nombreFamiliar.trim().ifBlank { "Familiar" })
                            ref.child("contacto_familiar").setValue(contactoFamiliar.trim())
                            ref.child("nombre_autoridad").setValue(nombreAutoridad.trim().ifBlank { "Emergencia" })
                            ref.child("numero_autoridad").setValue(numeroAutoridad.trim())
                            agregarLog("Contactos de emergencia actualizados por Tutor")
                            Toast.makeText(context, "Configuración guardada", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Guardar Configuración de Emergencia")
                    }
                }
            }

            // 4. GESTIÓN DE CUENTAS Y ROLES (RBAC)
            Text("Cuentas Vinculadas y Roles", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (listaUsuarios.isEmpty()) {
                        Text("Cargando cuentas...", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                    } else {
                        listaUsuarios.forEach { (uid, emailUser, rolUser) ->
                            val etiquetaRol = if (rolUser == "admin") "TUTOR" else "USUARIO"
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(emailUser, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                                    Text("Rol actual: $etiquetaRol", fontSize = 11.sp, color = Color.Gray)
                                }
                                TextButton(
                                    onClick = {
                                        val nuevoRol = if (rolUser == "admin") "usuario" else "admin"
                                        database.child("usuarios").child(uid).child("rol").setValue(nuevoRol)
                                        agregarLog("Rol cambiado para $emailUser")
                                    }
                                ) {
                                    Text(if (rolUser == "admin") "Bajar a Usuario" else "Hacer Tutor", fontSize = 12.sp)
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }

            // 5. REGISTRO DE AUDITORÍA
            Text("Registro de Auditoría (Logs)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp)) {
                    if (logsAuditoria.isEmpty()) {
                        Text("Sin eventos registrados aún.", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                    } else {
                        logsAuditoria.forEach { log ->
                            Text(log, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 2.dp))
                        }
                    }
                }
            }
        }
    }
}
