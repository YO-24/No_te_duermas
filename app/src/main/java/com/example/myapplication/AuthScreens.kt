package com.example.myapplication

import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PantallaLogin(navController: NavController) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var mensajeError by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val auth = FirebaseAuth.getInstance()

    // Control de fuerza bruta (ISO 27400 / OWASP): 5 intentos -> bloqueo de 15 minutos
    val prefs = remember { context.getSharedPreferences("seguridad_login", Context.MODE_PRIVATE) }
    var intentosFallidos by remember { mutableIntStateOf(prefs.getInt("intentos", 0)) }
    var bloqueadoHasta by remember { mutableLongStateOf(prefs.getLong("bloqueado_hasta", 0L)) }
    var tiempoRestanteSeg by remember { mutableLongStateOf(0L) }

    LaunchedEffect(bloqueadoHasta) {
        while (bloqueadoHasta > System.currentTimeMillis()) {
            tiempoRestanteSeg = (bloqueadoHasta - System.currentTimeMillis()) / 1000
            delay(1000)
        }
        if (bloqueadoHasta != 0L && System.currentTimeMillis() >= bloqueadoHasta) {
            bloqueadoHasta = 0L
            intentosFallidos = 0
            prefs.edit().putInt("intentos", 0).putLong("bloqueado_hasta", 0L).apply()
            mensajeError = null
        }
    }

    val estaBloqueado = bloqueadoHasta > System.currentTimeMillis()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "NO te duermas!",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Black,
            color = Color(0xFFB71C1C)
        )
        Spacer(modifier = Modifier.height(8.dp))
        IconoBombaExplotando()
        Spacer(modifier = Modifier.height(16.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 6.dp)
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Iniciar Sesión", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(16.dp))

                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Correo electrónico") },
                    enabled = !estaBloqueado,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Contraseña") },
                    visualTransformation = PasswordVisualTransformation(),
                    enabled = !estaBloqueado,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (mensajeError != null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = mensajeError!!,
                        color = Color(0xFFD32F2F),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                }

                if (estaBloqueado) {
                    val min = tiempoRestanteSeg / 60
                    val seg = tiempoRestanteSeg % 60
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = String.format("Acceso bloqueado por seguridad.\nIntenta en %02d:%02d", min, seg),
                        color = Color(0xFFB71C1C),
                        fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                Button(
                    onClick = {
                        if (email.isBlank() || password.isBlank()) {
                            mensajeError = "Completa todos los campos"
                            return@Button
                        }
                        auth.signInWithEmailAndPassword(email.trim(), password)
                            .addOnCompleteListener { task ->
                                if (task.isSuccessful) {
                                    intentosFallidos = 0
                                    prefs.edit().putInt("intentos", 0).apply()
                                    mensajeError = null

                                    val userId = auth.currentUser?.uid
                                    if (userId != null) {
                                        val db = FirebaseDatabase.getInstance().reference
                                        db.child("usuarios").child(userId).child("rol").get()
                                            .addOnSuccessListener { snapshot ->
                                                val rol = snapshot.value?.toString() ?: "usuario"
                                                if (rol == "admin") {
                                                    navController.navigate("panel_admin") {
                                                        popUpTo("login") { inclusive = true }
                                                    }
                                                } else {
                                                    navController.navigate("panel") {
                                                        popUpTo("login") { inclusive = true }
                                                    }
                                                }
                                            }.addOnFailureListener {
                                                navController.navigate("panel") {
                                                    popUpTo("login") { inclusive = true }
                                                }
                                            }
                                    }
                                } else {
                                    intentosFallidos += 1
                                    if (intentosFallidos >= 5) {
                                        val quinceMinMs = 15 * 60 * 1000L
                                        bloqueadoHasta = System.currentTimeMillis() + quinceMinMs
                                        prefs.edit()
                                            .putInt("intentos", intentosFallidos)
                                            .putLong("bloqueado_hasta", bloqueadoHasta)
                                            .apply()
                                        mensajeError = "Superaste los 5 intentos permitidos."
                                    } else {
                                        prefs.edit().putInt("intentos", intentosFallidos).apply()
                                        // Mensaje genérico para prevenir enumeración de usuarios
                                        mensajeError = "Correo o contraseña incorrectos (Intento $intentosFallidos/5)"
                                    }
                                }
                            }
                    },
                    enabled = !estaBloqueado,
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Ingresar", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }

                Spacer(modifier = Modifier.height(12.dp))

                TextButton(onClick = { navController.navigate("registro") }) {
                    Text("Registrarse", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                }

                TextButton(
                    onClick = {
                        if (email.isNotBlank()) {
                            auth.sendPasswordResetEmail(email.trim())
                            Toast.makeText(context, "Si el correo existe, se envió un enlace de recuperación", Toast.LENGTH_LONG).show()
                        } else {
                            mensajeError = "Escribe tu correo arriba para recuperar la contraseña"
                        }
                    }
                ) {
                    Text("¿Has olvidado tu contraseña?", fontSize = 13.sp, color = Color.Gray)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PantallaRegistro(navController: NavController) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var errorRegistro by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val auth = FirebaseAuth.getInstance()

    // Validación reactiva de complejidad de contraseña
    val tiene8Caracteres = password.length >= 8
    val tieneMayuscula = password.any { it.isUpperCase() }
    val tieneNumero = password.any { it.isDigit() }
    val tieneSimbolo = password.any { !it.isLetterOrDigit() }
    val contrasenasCoinciden = password.isNotEmpty() && password == confirmPassword

    val todoValido = tiene8Caracteres && tieneMayuscula && tieneNumero && tieneSimbolo && contrasenasCoinciden

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        IconoBombaExplotando(modifier = Modifier.size(80.dp))
        Spacer(modifier = Modifier.height(8.dp))
        Text("Crear Cuenta Segura", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black)
        Spacer(modifier = Modifier.height(16.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 6.dp)
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Correo electrónico") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Contraseña") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = confirmPassword,
                    onValueChange = { confirmPassword = it },
                    label = { Text("Repetir contraseña") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                val requisitosPendientes = buildList {
                    if (!tiene8Caracteres) add("Mínimo 8 caracteres")
                    if (!tieneMayuscula) add("Al menos una letra mayúscula")
                    if (!tieneNumero) add("Al menos un número")
                    if (!tieneSimbolo) add("Al menos un carácter especial (!@#\$%)")
                    if (confirmPassword.isNotEmpty() && !contrasenasCoinciden) add("Las contraseñas deben coincidir")
                }

                AnimatedVisibility(visible = requisitosPendientes.isNotEmpty()) {
                    Column(modifier = Modifier.padding(top = 12.dp)) {
                        Text(
                            text = "Requisitos pendientes:",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFB71C1C)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        requisitosPendientes.forEach { req ->
                            Text(
                                text = "• $req",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFD32F2F),
                                modifier = Modifier.padding(vertical = 2.dp)
                            )
                        }
                    }
                }

                AnimatedVisibility(visible = todoValido) {
                    Text(
                        text = "✓ Contraseña segura lista para registrar",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF2E7D32),
                        modifier = Modifier.padding(top = 12.dp)
                    )
                }

                if (errorRegistro != null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = errorRegistro!!,
                        color = Color(0xFFD32F2F),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                Button(
                    onClick = {
                        if (email.isBlank()) {
                            errorRegistro = "Ingresa un correo electrónico válido."
                            return@Button
                        }
                        auth.createUserWithEmailAndPassword(email.trim(), password)
                            .addOnCompleteListener { task ->
                                if (task.isSuccessful) {
                                    val uid = auth.currentUser?.uid
                                    if (uid != null) {
                                        val userRef = FirebaseDatabase.getInstance().reference.child("usuarios").child(uid)
                                        userRef.child("rol").setValue("usuario")
                                        userRef.child("email").setValue(email.trim())
                                    }
                                    auth.currentUser?.sendEmailVerification()
                                    Toast.makeText(context, "Cuenta creada. Revisa tu correo para verificarla.", Toast.LENGTH_LONG).show()
                                    navController.popBackStack()
                                } else {
                                    errorRegistro = "No se pudo completar el registro. Verifica los datos."
                                }
                            }
                    },
                    enabled = todoValido && email.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Registrar Cuenta", fontWeight = FontWeight.Bold)
                }

                Spacer(modifier = Modifier.height(8.dp))
                TextButton(
                    onClick = { navController.popBackStack() },
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    Text("Volver al inicio de sesión")
                }
            }
        }
    }
}
