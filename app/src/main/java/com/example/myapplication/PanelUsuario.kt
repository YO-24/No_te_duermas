package com.example.myapplication

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.navigation.NavController
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PanelMonitoreo(
    navController: NavController,
    modoTemaActual: ModoTema,
    onCambiarTema: (ModoTema) -> Unit
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val database = FirebaseDatabase.getInstance().reference
    val auth = FirebaseAuth.getInstance()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    // Pestaña activa en la barra inferior: 0 = Ajustes, 1 = Inicio (Normal), 2 = Mapa e Historial
    var tabSeleccionado by remember { mutableIntStateOf(1) }

    // Conectividad en tiempo real con Firebase (.info/connected)
    var firebaseConectado by remember { mutableStateOf(false) }

    // Estados IoT sincronizados con Firebase
    var alarmaArmada by remember { mutableStateOf(false) }
    var alertaMovimiento by remember { mutableStateOf(false) }

    // Modo de armado / sensibilidad persistido: "normal", "retardo_10s", "alta"
    var modoArmado by remember { mutableStateOf(PreferenciasMochila.obtenerModoArmado(context)) }
    var segundosCuentaRegresiva by remember { mutableIntStateOf(0) }

    // Alias de mochila y plantilla SMS personalizable
    var aliasMochila by remember { mutableStateOf(PreferenciasMochila.obtenerAlias(context)) }
    var plantillaSms by remember { mutableStateOf(PreferenciasMochila.obtenerPlantillaSms(context)) }

    // Ubicación GPS (última conocida destacada)
    var latitudActual by remember { mutableStateOf<Double?>(null) }
    var longitudActual by remember { mutableStateOf<Double?>(null) }
    var horaUltimoGps by remember { mutableStateOf("Sin reportes GPS aún") }
    var puntosRutaCount by remember { mutableIntStateOf(0) }

    // Restricciones y configuración de contactos
    var bloquearDesarmado by remember { mutableStateOf(false) }
    var bloquearContacto by remember { mutableStateOf(false) }
    var contactosPredeterminadosActivos by remember { mutableStateOf(true) }
    var smsAutomaticoActivo by remember { mutableStateOf(true) }
    var gpsAutomaticoActivo by remember { mutableStateOf(true) }

    // Contacto 1: Familiar (SMS)
    var nombreFamiliar by remember { mutableStateOf("Familiar") }
    var telefonoFamiliar by remember { mutableStateOf("") }

    // Contacto 2: Autoridad / Policía (editable)
    var nombreAutoridad by remember { mutableStateOf("Carabineros") }
    var numeroAutoridad by remember { mutableStateOf("133") }

    // PIN del Modo Tutor
    var pinTutorRemoto by remember { mutableStateOf("2026") }

    // Audio local personalizado persistido
    var uriTonoLocal by remember { mutableStateOf(PreferenciasMochila.obtenerUriTono(context)) }
    var nombreTono by remember { mutableStateOf(PreferenciasMochila.obtenerNombreTono(context)) }
    var sonidoLocalActivo by remember { mutableStateOf(PreferenciasMochila.esSonidoLocalActivo(context)) }

    // Diálogos
    var mostrarDialogoPinTutor by remember { mutableStateOf(false) }
    var pinIngresado by remember { mutableStateOf("") }
    var mostrarDialogoSeguridad by remember { mutableStateOf(false) }
    var mostrarDialogoAcercaDe by remember { mutableStateOf(false) }

    // Historial persistente cargado desde almacenamiento local
    val historialEventos = remember {
        mutableStateListOf<String>().apply {
            addAll(PreferenciasMochila.obtenerHistorial(context))
        }
    }

    fun registrarEvento(texto: String) {
        val actualizado = PreferenciasMochila.agregarEventoHistorial(context, texto)
        historialEventos.clear()
        historialEventos.addAll(actualizado)
    }

    fun activarAlarmaAhora() {
        alarmaArmada = true
        val sensibilidad = if (modoArmado == "alta") "alta" else "normal"
        val ref = database.child("mochila_01")
        ref.child("estado_alarma").setValue(true)
        ref.child("sensibilidad").setValue(sensibilidad)
        MonitoreoForegroundService.iniciar(context)
        registrarEvento("Alarma activada (Modo: $sensibilidad • 2do plano activo)")
    }

    fun apagarAlarmaAccion() {
        segundosCuentaRegresiva = 0
        AlarmaAudioPlayer.detenerAlarma()
        if (bloquearDesarmado) {
            Toast.makeText(
                context,
                "Sonido silenciado. El desarmado completo está restringido por el Tutor.",
                Toast.LENGTH_LONG
            ).show()
            registrarEvento("Sonido silenciado (desarmado restringido por Tutor)")
        } else {
            alarmaArmada = false
            alertaMovimiento = false
            database.child("mochila_01").child("estado_alarma").setValue(false)
            database.child("mochila_01").child("movimiento_detectado").setValue(false)
            MonitoreoForegroundService.detener(context)
            Toast.makeText(context, "Alarma apagada", Toast.LENGTH_SHORT).show()
            registrarEvento("Alarma apagada por el usuario")
        }
    }

    // Cuenta regresiva cuando el modo es "retardo_10s"
    LaunchedEffect(segundosCuentaRegresiva) {
        if (segundosCuentaRegresiva > 0) {
            delay(1000L)
            if (segundosCuentaRegresiva == 1) {
                segundosCuentaRegresiva = 0
                activarAlarmaAhora()
                Toast.makeText(context, "Alarma armada", Toast.LENGTH_SHORT).show()
            } else {
                segundosCuentaRegresiva -= 1
            }
        }
    }

    // Permisos en tiempo de ejecución (ISO 27400 + Android 13/14 notificaciones)
    val permisosLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { resultados ->
        val concedidos = resultados.values.count { it }
        registrarEvento("Permisos verificados ($concedidos/${resultados.size})")
    }

    fun solicitarPermisosCriticos() {
        val permisos = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.SEND_SMS
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permisos.add(Manifest.permission.READ_MEDIA_AUDIO)
            permisos.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        permisosLauncher.launch(permisos.toTypedArray())
    }

    // Selector persistente de audio local MP3/WAV (OpenDocument permite conservar permiso tras reiniciar)
    val selectorAudioLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
            val nombre = uri.lastPathSegment?.substringAfterLast("/") ?: "Audio local seleccionado"
            uriTonoLocal = uri
            nombreTono = nombre
            PreferenciasMochila.guardarTono(context, uri, nombre)
            Toast.makeText(context, "Tono local guardado", Toast.LENGTH_SHORT).show()
            registrarEvento("Tono local guardado: $nombre")
        }
    }

    LaunchedEffect(Unit) {
        solicitarPermisosCriticos()
    }

    // Sincronización en tiempo real con Firebase (.info/connected + mochila_01)
    LaunchedEffect(Unit) {
        FirebaseDatabase.getInstance().getReference(".info/connected")
            .addValueEventListener(object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    firebaseConectado = snapshot.getValue(Boolean::class.java) ?: false
                }
                override fun onCancelled(error: DatabaseError) {}
            })

        database.child("mochila_01").addValueEventListener(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val armada = snapshot.child("estado_alarma").getValue(Boolean::class.java) ?: false
                val mov = snapshot.child("movimiento_detectado").getValue(Boolean::class.java) ?: false

                val ubic = snapshot.child("ubicacion")
                latitudActual = ubic.child("lat").getValue(Double::class.java)
                longitudActual = ubic.child("lng").getValue(Double::class.java)
                horaUltimoGps = ubic.child("ultima_actualizacion").getValue(String::class.java) ?: "Sin reportes GPS aún"
                puntosRutaCount = snapshot.child("ruta_alerta").childrenCount.toInt()

                val rest = snapshot.child("restricciones")
                bloquearDesarmado = rest.child("bloquear_desarmado").getValue(Boolean::class.java) ?: false
                bloquearContacto = rest.child("bloquear_contacto").getValue(Boolean::class.java) ?: false
                contactosPredeterminadosActivos = rest.child("contactos_activos").getValue(Boolean::class.java) ?: true
                smsAutomaticoActivo = rest.child("sms_automatico").getValue(Boolean::class.java) ?: true
                gpsAutomaticoActivo = rest.child("gps_activo").getValue(Boolean::class.java) ?: true

                rest.child("nombre_familiar").getValue(String::class.java)?.let { if (it.isNotBlank()) nombreFamiliar = it }
                rest.child("contacto_familiar").getValue(String::class.java)?.let { telefonoFamiliar = it }
                rest.child("nombre_autoridad").getValue(String::class.java)?.let { if (it.isNotBlank()) nombreAutoridad = it }
                rest.child("numero_autoridad").getValue(String::class.java)?.let { if (it.isNotBlank()) numeroAutoridad = it }
                pinTutorRemoto = rest.child("pin_tutor").getValue(String::class.java) ?: "2026"

                // Garantiza que el servicio en segundo plano esté corriendo si la alarma está armada
                if (armada && !MonitoreoForegroundService.estaActivo) {
                    MonitoreoForegroundService.iniciar(context)
                }

                // Refrescar historial local con posibles eventos registrados por el ForegroundService
                historialEventos.clear()
                historialEventos.addAll(PreferenciasMochila.obtenerHistorial(context))

                alarmaArmada = armada
                alertaMovimiento = mov
            }

            override fun onCancelled(error: DatabaseError) {}
        })
    }

    // Diálogo PIN de Modo Tutor
    if (mostrarDialogoPinTutor) {
        AlertDialog(
            onDismissRequest = { mostrarDialogoPinTutor = false; pinIngresado = "" },
            title = { Text("Activar Modo Tutor", fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Text(
                        "Ingresa el PIN de Tutor (por defecto 2026) para revisar ubicación GPS y gestionar restricciones del dispositivo.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = pinIngresado,
                        onValueChange = { pinIngresado = it },
                        label = { Text("PIN de Tutor") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (pinIngresado == pinTutorRemoto) {
                        mostrarDialogoPinTutor = false
                        pinIngresado = ""
                        navController.navigate("panel_admin")
                    } else {
                        Toast.makeText(context, "PIN incorrecto", Toast.LENGTH_SHORT).show()
                    }
                }) {
                    Text("Entrar")
                }
            },
            dismissButton = {
                TextButton(onClick = { mostrarDialogoPinTutor = false; pinIngresado = "" }) {
                    Text("Cancelar")
                }
            }
        )
    }

    // Diálogo Seguridad y Permisos (ISO 27400)
    if (mostrarDialogoSeguridad) {
        val gpsOk = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val smsOk = ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED
        val notifOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true
        val audioOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED
        } else true

        AlertDialog(
            onDismissRequest = { mostrarDialogoSeguridad = false },
            title = { Text("Seguridad y Privacidad", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Estándar aplicado: ISO/IEC 27400 (IoT)", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                    Text("• Cifrado en tránsito: TLS/HTTPS (Firebase)", style = MaterialTheme.typography.bodySmall)
                    Text("• Protección fuerza bruta: 5 intentos / 15 min", style = MaterialTheme.typography.bodySmall)
                    Text("• Monitoreo 2do plano: Servicio en primer plano", style = MaterialTheme.typography.bodySmall)
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    Text("Permisos del dispositivo:", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                    Text("• Ubicación GPS: ${if (gpsOk) "Concedido ✓" else "Pendiente"}", style = MaterialTheme.typography.bodySmall)
                    Text("• Envío de SMS: ${if (smsOk) "Concedido ✓" else "Pendiente"}", style = MaterialTheme.typography.bodySmall)
                    Text("• Notificaciones: ${if (notifOk) "Concedido ✓" else "Pendiente"}", style = MaterialTheme.typography.bodySmall)
                    Text("• Audio Local: ${if (audioOk) "Concedido ✓" else "Pendiente"}", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(onClick = {
                    mostrarDialogoSeguridad = false
                    solicitarPermisosCriticos()
                }) {
                    Text("Solicitar Permisos")
                }
            },
            dismissButton = {
                TextButton(onClick = { mostrarDialogoSeguridad = false }) {
                    Text("Cerrar")
                }
            }
        )
    }

    // Diálogo Acerca de / Guía rápida
    if (mostrarDialogoAcercaDe) {
        AlertDialog(
            onDismissRequest = { mostrarDialogoAcercaDe = false },
            title = { Text("NO te duermas! v1.1", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Sistema inteligente antirrobo IoT para mochila.", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                    Text("• Hardware: Arduino Uno + ESP32 (Wi-Fi)", style = MaterialTheme.typography.bodySmall)
                    Text("• Nube: Firebase Auth & Realtime Database", style = MaterialTheme.typography.bodySmall)
                    Text("• Funciones avanzadas: Monitoreo con pantalla bloqueada, rastreo GPS continuo cada 15s en alerta, modo retardo 10s, sensibilidad ajustable e historial persistente.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = { mostrarDialogoAcercaDe = false }) {
                    Text("Entendido")
                }
            }
        )
    }

    // =========================================================================
    // MENÚ LATERAL (3 BARRITAS)
    // =========================================================================
    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(16.dp)
                ) {
                    Text(
                        text = "Menú",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = auth.currentUser?.email ?: "Sesión activa",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.Gray
                    )
                    HorizontalDivider(modifier = Modifier.padding(vertical = 14.dp))

                    // 1. Selector de Tema (Claro / Oscuro / Sistema)
                    Text(
                        text = "Apariencia",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ModoTema.entries.forEach { opcion ->
                            FilterChip(
                                selected = modoTemaActual == opcion,
                                onClick = { onCambiarTema(opcion) },
                                label = { Text(opcion.etiqueta, fontSize = 12.sp) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 14.dp))

                    // 2. Estado del Hardware Vinculado + Conectividad
                    Text(
                        text = "Dispositivo Vinculado",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("$aliasMochila (mochila_01)", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                            Text(
                                text = if (firebaseConectado) "Nube: En línea (Firebase TLS)" else "Nube: Reconectando...",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (firebaseConectado) Color(0xFF2E7D32) else Color(0xFFE65100)
                            )
                            Text(
                                text = if (alarmaArmada) "Servicio 2do plano: Activo ✓" else "Servicio 2do plano: En espera",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Bold,
                                color = if (alarmaArmada) MaterialTheme.colorScheme.primary else Color.Gray
                            )
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 14.dp))

                    NavigationDrawerItem(
                        icon = { Icon(Icons.Default.Lock, contentDescription = null) },
                        label = { Text("Seguridad y Permisos") },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            mostrarDialogoSeguridad = true
                        }
                    )

                    NavigationDrawerItem(
                        icon = { Icon(Icons.Default.Info, contentDescription = null) },
                        label = { Text("Acerca de la App") },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            mostrarDialogoAcercaDe = true
                        }
                    )

                    Spacer(modifier = Modifier.weight(1f))

                    Button(
                        onClick = {
                            AlarmaAudioPlayer.detenerAlarma()
                            MonitoreoForegroundService.detener(context)
                            auth.signOut()
                            navController.navigate("login") { popUpTo(0) { inclusive = true } }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF212121)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.ExitToApp, contentDescription = null, tint = Color.White)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Cerrar Sesión", color = Color.White)
                    }
                }
            }
        }
    ) {
        Scaffold(
            topBar = {
                val tituloBarra = when (tabSeleccionado) {
                    0 -> "Ajustes"
                    2 -> "Mapa e Historial"
                    else -> "NO te duermas!"
                }
                TopAppBar(
                    title = { Text(tituloBarra, fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Default.Menu, contentDescription = "Abrir menú", tint = Color.White)
                        }
                    },
                    actions = {
                        // Indicador visual compacto de conexión en la barra superior
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (firebaseConectado) Color(0xFF1B5E20) else Color(0xFF424242),
                            modifier = Modifier.padding(end = 12.dp)
                        ) {
                            Text(
                                text = if (firebaseConectado) "● En línea" else "○ Sin red",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color(0xFFB71C1C),
                        titleContentColor = Color.White
                    )
                )
            },
            bottomBar = {
                Surface(
                    shadowElevation = 10.dp,
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(vertical = 10.dp, horizontal = 24.dp),
                        horizontalArrangement = Arrangement.SpaceAround,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BotonCircularNav(
                            icono = Icons.Default.Settings,
                            etiqueta = "Ajustes",
                            seleccionado = tabSeleccionado == 0,
                            onClick = { tabSeleccionado = 0 }
                        )
                        BotonCircularNav(
                            icono = Icons.Default.Home,
                            etiqueta = "Inicio",
                            seleccionado = tabSeleccionado == 1,
                            onClick = { tabSeleccionado = 1 }
                        )
                        BotonCircularNav(
                            icono = Icons.Default.LocationOn,
                            etiqueta = "Mapa",
                            seleccionado = tabSeleccionado == 2,
                            onClick = { tabSeleccionado = 2 }
                        )
                    }
                }
            }
        ) { paddingValues ->
            when (tabSeleccionado) {
                // =============================================================
                // TAB 0: AJUSTES
                // =============================================================
                0 -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(paddingValues),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 36.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        item {
                            Text("Personalización de Mochila y SMS", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }

                        item {
                            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedTextField(
                                        value = aliasMochila,
                                        onValueChange = { aliasMochila = it },
                                        label = { Text("Nombre o alias de la mochila") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    OutlinedTextField(
                                        value = plantillaSms,
                                        onValueChange = { plantillaSms = it },
                                        label = { Text("Mensaje SMS de emergencia (usa {mochila})") },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Text(
                                        text = "Vista previa: ${plantillaSms.replace("{mochila}", aliasMochila.ifBlank { "Mochila Principal" })} Ubicación: https://maps.google.com/...",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.Gray
                                    )
                                    Button(
                                        onClick = {
                                            PreferenciasMochila.guardarAlias(context, aliasMochila)
                                            PreferenciasMochila.guardarPlantillaSms(context, plantillaSms)
                                            aliasMochila = PreferenciasMochila.obtenerAlias(context)
                                            plantillaSms = PreferenciasMochila.obtenerPlantillaSms(context)
                                            Toast.makeText(context, "Personalización guardada", Toast.LENGTH_SHORT).show()
                                            registrarEvento("Alias y mensaje SMS personalizados")
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("Guardar Personalización")
                                    }
                                }
                            }
                        }

                        item {
                            Text("Contactos Predeterminados", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }

                        item {
                            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Permitir contactos predeterminados", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                                            Text("Habilita SMS al familiar y llamada rápida a autoridad", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                                        }
                                        Switch(
                                            checked = contactosPredeterminadosActivos,
                                            enabled = !bloquearContacto,
                                            onCheckedChange = { activo ->
                                                contactosPredeterminadosActivos = activo
                                                database.child("mochila_01").child("restricciones")
                                                    .child("contactos_activos").setValue(activo)
                                            }
                                        )
                                    }

                                    if (contactosPredeterminadosActivos) {
                                        HorizontalDivider()

                                        Text("1. Contacto Familiar (SMS automático)", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                        OutlinedTextField(
                                            value = nombreFamiliar,
                                            onValueChange = { if (!bloquearContacto) nombreFamiliar = it },
                                            label = { Text("Nombre del familiar (ej. Mamá, Papá)") },
                                            enabled = !bloquearContacto,
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        OutlinedTextField(
                                            value = telefonoFamiliar,
                                            onValueChange = { if (!bloquearContacto) telefonoFamiliar = it },
                                            label = { Text("Número de teléfono (ej. +56912345678)") },
                                            enabled = !bloquearContacto,
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )

                                        HorizontalDivider()

                                        Text("2. Contacto de Autoridad / Emergencia", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge, color = Color(0xFF2E7D32))
                                        OutlinedTextField(
                                            value = nombreAutoridad,
                                            onValueChange = { if (!bloquearContacto) nombreAutoridad = it },
                                            label = { Text("Institución (ej. Carabineros, Guardia Civil, PDI)") },
                                            enabled = !bloquearContacto,
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        OutlinedTextField(
                                            value = numeroAutoridad,
                                            onValueChange = { if (!bloquearContacto) numeroAutoridad = it },
                                            label = { Text("Número de emergencia (ej. 133, 062, 911)") },
                                            enabled = !bloquearContacto,
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )

                                        if (bloquearContacto) {
                                            Text(
                                                "La edición de contactos está bloqueada por el Tutor.",
                                                color = MaterialTheme.colorScheme.primary,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.Bold
                                            )
                                        } else {
                                            Button(
                                                onClick = {
                                                    val ref = database.child("mochila_01").child("restricciones")
                                                    ref.child("nombre_familiar").setValue(nombreFamiliar.trim().ifBlank { "Familiar" })
                                                    ref.child("contacto_familiar").setValue(telefonoFamiliar.trim())
                                                    ref.child("nombre_autoridad").setValue(nombreAutoridad.trim().ifBlank { "Emergencia" })
                                                    ref.child("numero_autoridad").setValue(numeroAutoridad.trim())
                                                    Toast.makeText(context, "Contactos guardados correctamente", Toast.LENGTH_SHORT).show()
                                                    registrarEvento("Contactos predeterminados actualizados")
                                                },
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text("Guardar Contactos")
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        item {
                            Text("Audio y Tono de Alarma", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }

                        item {
                            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Tono guardado: $nombreTono", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            onClick = { selectorAudioLauncher.launch(arrayOf("audio/*")) },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text("Elegir Audio Local", fontSize = 12.sp)
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                AlarmaAudioPlayer.iniciarAlarma(context, uriTonoLocal)
                                                Toast.makeText(context, "Probando sonido...", Toast.LENGTH_SHORT).show()
                                            }
                                        ) {
                                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Text("Probar", fontSize = 12.sp)
                                        }
                                        OutlinedButton(onClick = { AlarmaAudioPlayer.detenerAlarma() }) {
                                            Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Reproducir tono en el celular al saltar alarma", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                        Switch(
                                            checked = sonidoLocalActivo,
                                            onCheckedChange = {
                                                sonidoLocalActivo = it
                                                PreferenciasMochila.guardarSonidoLocalActivo(context, it)
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        item {
                            Text("Control Parental / Autoridad", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }

                        item {
                            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Modo Tutor", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "Permite a un padre, madre o encargado revisar la ubicación GPS, modificar permisos y restringir opciones en el dispositivo vinculado.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.Gray
                                    )
                                    Button(
                                        onClick = { mostrarDialogoPinTutor = true },
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF212121)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(18.dp), tint = Color.White)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Abrir Modo Tutor", color = Color.White)
                                    }
                                }
                            }
                        }
                    }
                }

                // =============================================================
                // TAB 1: MENÚ NORMAL / INICIO
                // =============================================================
                1 -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(paddingValues),
                        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 36.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // 1. Interruptor Principal + Cuenta regresiva si aplica
                        item {
                            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(20.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = when {
                                                    segundosCuentaRegresiva > 0 -> "Armando en ${segundosCuentaRegresiva}s..."
                                                    alarmaArmada -> "Alarma Activada"
                                                    else -> "Alarma Desactivada"
                                                },
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = when {
                                                    bloquearDesarmado -> "Restringido: Solo el Tutor puede desarmar"
                                                    segundosCuentaRegresiva > 0 -> "Guarda tu mochila ahora sin generar falsas alarmas"
                                                    alarmaArmada -> "Monitoreo en 2do plano y GPS continuo listos"
                                                    else -> "Al activarse, vigila incluso con pantalla bloqueada"
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = if (bloquearDesarmado) MaterialTheme.colorScheme.primary else Color.Gray
                                            )
                                        }
                                        Switch(
                                            checked = alarmaArmada || segundosCuentaRegresiva > 0,
                                            onCheckedChange = { nuevoEstado ->
                                                if (!nuevoEstado) {
                                                    if (segundosCuentaRegresiva > 0) {
                                                        segundosCuentaRegresiva = 0
                                                        Toast.makeText(context, "Armado cancelado", Toast.LENGTH_SHORT).show()
                                                    } else if (bloquearDesarmado) {
                                                        Toast.makeText(context, "Restringido por el Tutor. Entra a Ajustes > Modo Tutor.", Toast.LENGTH_LONG).show()
                                                    } else {
                                                        apagarAlarmaAccion()
                                                    }
                                                } else {
                                                    if (modoArmado == "retardo_10s") {
                                                        segundosCuentaRegresiva = 10
                                                    } else {
                                                        activarAlarmaAhora()
                                                    }
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        // 2. Selector de Modo de Armado y Sensibilidad
                        item {
                            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Modo de Armado y Sensibilidad", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        val opciones = listOf(
                                            Triple("normal", "Normal", "Armado inmediato"),
                                            Triple("retardo_10s", "Retardo 10s", "10s para guardar"),
                                            Triple("alta", "Alta Sens.", "Lugares públicos")
                                        )
                                        opciones.forEach { (codigo, titulo, _) ->
                                            FilterChip(
                                                selected = modoArmado == codigo,
                                                onClick = {
                                                    modoArmado = codigo
                                                    PreferenciasMochila.guardarModoArmado(context, codigo)
                                                    val sens = if (codigo == "alta") "alta" else "normal"
                                                    database.child("mochila_01").child("sensibilidad").setValue(sens)
                                                    Toast.makeText(context, "Modo: $titulo", Toast.LENGTH_SHORT).show()
                                                },
                                                label = { Text(titulo, fontSize = 11.sp) },
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }
                                    Text(
                                        text = when (modoArmado) {
                                            "retardo_10s" -> "Cuenta regresiva de 10 segundos antes de activar sensores."
                                            "alta" -> "Sensibilidad máxima activada para transporte público o bibliotecas."
                                            else -> "Activación instantánea con sensibilidad estándar."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.Gray
                                    )
                                }
                            }
                        }

                        // 3. Tarjeta de Estado Visual
                        item {
                            ElevatedCard(
                                modifier = Modifier.fillMaxWidth().height(124.dp),
                                colors = CardDefaults.elevatedCardColors(
                                    containerColor = if (alertaMovimiento && alarmaArmada) Color(0xFFD32F2F) else Color(0xFF2E7D32)
                                )
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxSize().padding(18.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = if (alertaMovimiento && alarmaArmada) Icons.Default.Warning else Icons.Default.Check,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(40.dp)
                                    )
                                    Spacer(modifier = Modifier.width(14.dp))
                                    Column {
                                        Text(
                                            text = if (alertaMovimiento && alarmaArmada) "¡ALERTA ACTIVA!" else aliasMochila.uppercase(),
                                            color = Color.White,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Black
                                        )
                                        Text(
                                            text = if (alertaMovimiento && alarmaArmada) "Rastreo GPS continuo y SMS enviados" else "Protegida • ESP32 / Wi-Fi",
                                            color = Color.White.copy(alpha = 0.9f),
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                            }
                        }

                        // 4. Botón Apagar Alarma
                        item {
                            Button(
                                onClick = { apagarAlarmaAccion() },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (alertaMovimiento || alarmaArmada) Color(0xFFB71C1C) else Color(0xFF424242)
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().height(54.dp)
                            ) {
                                Icon(Icons.Default.Notifications, contentDescription = null, tint = Color.White)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Apagar Alarma", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            }
                        }

                        // 5. Llamada Rápida a Autoridad
                        if (contactosPredeterminadosActivos && numeroAutoridad.isNotBlank()) {
                            item {
                                Button(
                                    onClick = { EmergenciaHelper.abrirMarcadorAutoridad(context, numeroAutoridad) },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1B5E20)),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth().height(52.dp)
                                ) {
                                    Icon(Icons.Default.Call, contentDescription = null, tint = Color.White)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Llamar a $nombreAutoridad ($numeroAutoridad)", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                }
                            }
                        }

                        // 6. Prueba rápida de flujo completo para demostración
                        item {
                            OutlinedButton(
                                onClick = {
                                    activarAlarmaAhora()
                                    database.child("mochila_01").child("movimiento_detectado").setValue(true)
                                    registrarEvento("Simulación de alerta ejecutada desde Inicio")
                                    Toast.makeText(context, "Simulando alerta completa (Audio + GPS + SMS)...", Toast.LENGTH_SHORT).show()
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Probar Flujo de Alerta (Demo)", fontSize = 13.sp)
                            }
                        }
                    }
                }

                // =============================================================
                // TAB 2: MAPA GPS E HISTORIAL DE EVENTOS PERSISTENTE
                // =============================================================
                2 -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(paddingValues),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 36.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        item {
                            Text("Última Ubicación Conocida", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }

                        item {
                            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            Icons.Default.LocationOn,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(32.dp)
                                        )
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column {
                                            Text(
                                                text = if (latitudActual != null && longitudActual != null) {
                                                    "Lat: ${"%.5f".format(latitudActual)} | Lng: ${"%.5f".format(longitudActual)}"
                                                } else {
                                                    "Sin coordenadas registradas"
                                                },
                                                fontWeight = FontWeight.Bold,
                                                style = MaterialTheme.typography.bodyMedium
                                            )
                                            Text("Último reporte: $horaUltimoGps", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                                            if (puntosRutaCount > 0) {
                                                Text(
                                                    text = "Puntos de rastreo continuo guardados: $puntosRutaCount",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                    }

                                    Text(
                                        text = "Durante una alerta activa, el GPS actualiza la ruta automáticamente cada 15 segundos.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.Gray
                                    )

                                    Button(
                                        onClick = {
                                            if (latitudActual != null && longitudActual != null) {
                                                EmergenciaHelper.abrirEnGoogleMaps(context, latitudActual!!, longitudActual!!)
                                            } else {
                                                Toast.makeText(context, "Aún no hay una ubicación registrada", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        enabled = latitudActual != null && longitudActual != null,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(Icons.Default.LocationOn, contentDescription = null)
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Abrir Ubicación en Google Maps")
                                    }
                                }
                            }
                        }

                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Historial de Seguridad", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    TextButton(
                                        onClick = {
                                            if (historialEventos.isNotEmpty()) {
                                                clipboardManager.setText(AnnotatedString(historialEventos.joinToString("\n")))
                                                Toast.makeText(context, "Historial copiado al portapapeles", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    ) {
                                        Text("Copiar", fontSize = 12.sp)
                                    }
                                    TextButton(
                                        onClick = {
                                            PreferenciasMochila.limpiarHistorial(context)
                                            historialEventos.clear()
                                            Toast.makeText(context, "Historial limpiado", Toast.LENGTH_SHORT).show()
                                        }
                                    ) {
                                        Text("Limpiar", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }

                        item {
                            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (historialEventos.isEmpty()) {
                                        Text("No hay eventos registrados todavía.", color = Color.Gray, style = MaterialTheme.typography.bodySmall)
                                    } else {
                                        historialEventos.forEach { evento ->
                                            Text("• $evento", style = MaterialTheme.typography.bodySmall)
                                            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BotonCircularNav(
    icono: ImageVector,
    etiqueta: String,
    seleccionado: Boolean,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(46.dp)
                .clip(CircleShape)
                .background(
                    if (seleccionado) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.surfaceVariant
                )
        ) {
            Icon(
                imageVector = icono,
                contentDescription = etiqueta,
                tint = if (seleccionado) Color.White else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(24.dp)
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = etiqueta,
            fontSize = 11.sp,
            fontWeight = if (seleccionado) FontWeight.Bold else FontWeight.Normal,
            color = if (seleccionado) MaterialTheme.colorScheme.primary else Color.Gray
        )
    }
}
