package com.example.myapplication

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController

enum class ModoTema(val codigo: String, val etiqueta: String) {
    SISTEMA("sistema", "Sistema"),
    CLARO("claro", "Claro"),
    OSCURO("oscuro", "Oscuro");

    companion object {
        fun desdeCodigo(codigo: String?): ModoTema =
            entries.find { it.codigo == codigo } ?: SISTEMA
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("preferencias_app", Context.MODE_PRIVATE)
        val temaInicial = ModoTema.desdeCodigo(prefs.getString("modo_tema", ModoTema.SISTEMA.codigo))

        setContent {
            var modoTema by remember { mutableStateOf(temaInicial) }
            val usarOscuro = when (modoTema) {
                ModoTema.CLARO -> false
                ModoTema.OSCURO -> true
                ModoTema.SISTEMA -> isSystemInDarkTheme()
            }

            val esquemaColores = if (usarOscuro) {
                darkColorScheme(
                    primary = Color(0xFFEF5350),
                    onPrimary = Color.White,
                    secondary = Color(0xFFE0E0E0),
                    background = Color(0xFF121212),
                    surface = Color(0xFF1E1E1E),
                    surfaceVariant = Color(0xFF2A2A2A),
                    onBackground = Color(0xFFF5F5F5),
                    onSurface = Color(0xFFF5F5F5)
                )
            } else {
                lightColorScheme(
                    primary = Color(0xFFB71C1C),
                    onPrimary = Color.White,
                    secondary = Color(0xFF212121),
                    background = Color(0xFFF5F5F5),
                    surface = Color.White,
                    surfaceVariant = Color(0xFFEEEEEE),
                    onBackground = Color(0xFF1C1B1F),
                    onSurface = Color(0xFF1C1B1F)
                )
            }

            MaterialTheme(colorScheme = esquemaColores) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    AppNavegacion(
                        modoTemaActual = modoTema,
                        onCambiarTema = { nuevoTema ->
                            modoTema = nuevoTema
                            prefs.edit().putString("modo_tema", nuevoTema.codigo).apply()
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun AppNavegacion(
    modoTemaActual: ModoTema,
    onCambiarTema: (ModoTema) -> Unit
) {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = "login") {
        composable(route = "login") { PantallaLogin(navController) }
        composable(route = "registro") { PantallaRegistro(navController) }
        composable(route = "panel") {
            PanelMonitoreo(
                navController = navController,
                modoTemaActual = modoTemaActual,
                onCambiarTema = onCambiarTema
            )
        }
        composable(route = "panel_admin") { PanelAdmin(navController) }
    }
}
