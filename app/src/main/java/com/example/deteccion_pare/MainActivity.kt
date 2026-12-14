// App Control señal PARE (IoT)
// Versión con login real (Firebase Authentication) e historial en Cloud Firestore (solo sensores reales).
package com.example.deteccion_pare

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale

// ---------- Colores y modelos ----------
private val Verde = Color(0xFF1B7F4B)
private val Rojo = Color(0xFFB3261E)
private val Azul = Color(0xFF1F5FBF)

data class Evento(val fecha: String, val seDetuvo: Boolean, val velocidadCms: Double)

// Indica si la app está en pantalla, para no consultar la placa en segundo plano
object EstadoApp {
    @Volatile var visible = true
}

class MainActivity : ComponentActivity() {
    override fun onStart() {
        super.onStart()
        EstadoApp.visible = true
    }

    override fun onStop() {
        EstadoApp.visible = false
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Azul)) {
                PareApp()
            }
        }
    }
}

// ---------- Raíz: Login -> lectura del rol -> pantalla principal ----------
@Composable
fun PareApp() {
    var sesion by remember { mutableStateOf(FirebaseAuth.getInstance().currentUser != null) }
    if (!sesion) {
        LoginScreen(onLogin = { sesion = true })
    } else {
        RolGate(onSalir = {
            FirebaseAuth.getInstance().signOut()
            sesion = false
        })
    }
}

// Lee el rol del usuario desde Firestore: colección "usuarios", documento = UID
@Composable
fun RolGate(onSalir: () -> Unit) {
    var rol by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var cargando by remember { mutableStateOf(true) }
    var intento by remember { mutableIntStateOf(0) }

    LaunchedEffect(intento) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (uid == null) {
            error = "No hay una sesión activa."
            cargando = false
            return@LaunchedEffect
        }
        cargando = true
        error = null
        FirebaseFirestore.getInstance().collection("usuarios").document(uid).get()
            .addOnSuccessListener { doc ->
                val r = doc.getString("rol")?.trim()?.lowercase()
                if (r == "admin" || r == "trabajador") {
                    rol = r
                } else {
                    error = "Tu cuenta no tiene un rol válido. Habla con el administrador."
                }
                cargando = false
            }
            .addOnFailureListener { e ->
                android.util.Log.w("Rol", "No se pudo leer el rol", e)
                error = "No se pudo leer tu perfil. Revisa tu conexión."
                cargando = false
            }
    }

    val rolActual = rol
    when {
        cargando -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        rolActual != null -> MainScreen(rol = rolActual, onSalir = onSalir)
        else -> Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(error ?: "Ocurrió un error.", color = Rojo)
            Spacer(Modifier.height(16.dp))
            Button(onClick = { intento++ }) { Text("Reintentar") }
            TextButton(onClick = onSalir) { Text("Salir") }
        }
    }
}

// ---------- 1. Login con Firebase Authentication ----------
@Composable
fun LoginScreen(onLogin: () -> Unit) {
    var correo by remember { mutableStateOf("") }
    var clave by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var cargando by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text("Control señal PARE", fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text(
            "Inicia sesión para monitorear y controlar el dispositivo.",
            modifier = Modifier.padding(top = 8.dp, bottom = 32.dp)
        )
        OutlinedTextField(
            value = correo, onValueChange = { correo = it },
            label = { Text("Correo electrónico") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = clave, onValueChange = { clave = it },
            label = { Text("Contraseña") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth()
        )
        error?.let {
            Text(it, color = Rojo, modifier = Modifier.padding(top = 8.dp))
        }
        TextButton(onClick = { /* TODO: recuperar contraseña */ }) {
            Text("¿Olvidaste tu contraseña?")
        }
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = {
                if (correo.isBlank() || clave.isBlank()) {
                    error = "Ingresa correo y contraseña."
                } else {
                    cargando = true
                    error = null
                    FirebaseAuth.getInstance()
                        .signInWithEmailAndPassword(correo.trim(), clave)
                        .addOnCompleteListener { tarea ->
                            cargando = false
                            if (tarea.isSuccessful) {
                                onLogin()
                            } else {
                                android.util.Log.w("Login", "Falló el inicio de sesión", tarea.exception)
                                error = "Correo o contraseña incorrectos."
                            }
                        }
                }
            },
            enabled = !cargando,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(12.dp)
        ) { Text(if (cargando) "Ingresando..." else "Iniciar sesión", fontSize = 16.sp) }
        Text(
            "Las cuentas las crea el administrador · Conexión cifrada (TLS)",
            fontSize = 12.sp,
            modifier = Modifier.padding(top = 24.dp).align(Alignment.CenterHorizontally)
        )
    }
}

// ---------- Pantalla principal con barra inferior ----------
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(rol: String, onSalir: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    val contexto = LocalContext.current
    val configPlaca = remember { ConfigPlaca(contexto) }
    var estadoPlaca by remember { mutableStateOf<EstadoPlaca?>(null) }
    var errorPlaca by remember { mutableStateOf<String?>(null) }
    var ultimoBootGuardado by remember { mutableStateOf(-1L) }
    var ultimoIdGuardado by remember { mutableStateOf(-1L) }

    // Consulta /estado cada segundo mientras la app está visible
    LaunchedEffect(Unit) {
        while (true) {
            if (EstadoApp.visible) {
                when (val r = PlacaClient.obtenerEstado(configPlaca.ip, configPlaca.token)) {
                    is ResultadoPlaca.Ok -> {
                        val nuevoEstado = r.datos
                        estadoPlaca = nuevoEstado
                        errorPlaca = null

                        if (!nuevoEstado.ultimoSimulado &&
                            nuevoEstado.idEvento > 0L &&
                            (nuevoEstado.bootId != ultimoBootGuardado || nuevoEstado.idEvento != ultimoIdGuardado)
                        ) {
                            ultimoBootGuardado = nuevoEstado.bootId
                            ultimoIdGuardado = nuevoEstado.idEvento
                            guardarEventoEnFirestore(nuevoEstado)
                        }
                    }
                    is ResultadoPlaca.Error -> errorPlaca = r.mensaje
                }
            }
            delay(1000)
        }
    }

    val esAdmin = rol == "admin"
    val pestanas = if (esAdmin) listOf("Monitoreo", "Control", "Historial", "Usuarios")
    else listOf("Monitoreo", "Control", "Historial")

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Control PARE", fontWeight = FontWeight.Bold)
                        Text(if (rol == "admin") "Administrador" else "Trabajador", fontSize = 12.sp)
                    }
                },
                actions = { TextButton(onClick = onSalir) { Text("Salir") } }
            )
        },
        bottomBar = {
            NavigationBar {
                pestanas.forEachIndexed { i, nombre ->
                    NavigationBarItem(
                        selected = tab == i, onClick = { tab = i },
                        icon = {},
                        label = { Text(nombre) }
                    )
                }
            }
        }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (tab) {
                0 -> MonitoreoScreen(estado = estadoPlaca, errorPlaca = errorPlaca)
                1 -> ControlScreen(estado = estadoPlaca, errorPlaca = errorPlaca, esAdmin = esAdmin)
                2 -> HistorialScreen()
                3 -> if (esAdmin) UsuariosScreen()
                else -> {}
            }
        }
    }
}

// ---------- 2. Monitoreo (datos en vivo desde la placa) ----------
@Composable
fun MonitoreoScreen(estado: EstadoPlaca?, errorPlaca: String?) {
    val seDetuvo = estado?.ultimoResultado == "SE DETUVO"
    val noSeDetuvo = estado?.ultimoResultado == "NO SE DETUVO"
    val hayResultado = seDetuvo || noSeDetuvo
    val colorResultado = when {
        seDetuvo -> Verde
        noSeDetuvo -> Rojo
        else -> Color(0xFF4A5B6A)
    }
    val titulo = when {
        seDetuvo -> "SE DETUVO"
        noSeDetuvo -> "NO SE DETUVO"
        else -> "SIN DATOS AÚN"
    }
    val (textoEstado, colorEstado) = when {
        errorPlaca != null -> "Sin conexión" to Rojo
        estado != null -> "Conectado" to Verde
        else -> "Conectando..." to Color(0xFF4A5B6A)
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Estado de la placa", fontSize = 13.sp)
            Text(textoEstado, color = colorEstado, fontWeight = FontWeight.Bold)
        }

        if (errorPlaca != null) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(errorPlaca, color = Rojo, fontWeight = FontWeight.Bold)
                    Text("Revisa la IP y el token en la tarjeta Dispositivo, y que el teléfono esté en la misma red WiFi que la placa.", fontSize = 13.sp)
                }
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Último resultado", fontSize = 12.sp)
                    Text(titulo, color = colorResultado, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    if (estado != null && hayResultado) {
                        Text("Velocidad estimada: ${"%.1f".format(estado.ultimaVelocidadCMS)} cm/s")
                    }
                    if (estado != null) {
                        Text("Semáforo: ${estado.semaforo}", fontSize = 13.sp)
                    }
                    if (estado != null && estado.ultimoSimulado && hayResultado) {
                        Text("Resultado simulado (prueba)", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Semaforo(rojo = estado?.semaforo == "rojo", verde = estado?.semaforo == "verde")
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val valorDistancia = when {
                estado == null -> "—"
                estado.distanciaCM >= 999 -> "Sin lectura"
                else -> "${estado.distanciaCM} cm"
            }
            val valorTouch = when {
                estado == null -> "—"
                estado.touch -> "Contacto"
                else -> "Sin contacto"
            }
            DatoCard(
                "Distancia (HC-SR04)", valorDistancia,
                "Auto en zona: ${if (estado?.autoEnRango == true) "Sí" else "No"}",
                Modifier.weight(1f)
            )
            DatoCard("Sensor touch", valorTouch, "Línea de PARE", Modifier.weight(1f))
        }

        PlacaCard()

        Text("Los datos se actualizan cada segundo mientras la app está abierta.", fontSize = 12.sp)
    }
}

@Composable
fun DatoCard(titulo: String, valor: String, detalle: String, modifier: Modifier = Modifier) {
    Card(modifier) {
        Column(Modifier.padding(16.dp)) {
            Text(titulo, fontSize = 12.sp)
            Text(valor, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(detalle, fontSize = 13.sp)
        }
    }
}

@Composable
fun Semaforo(rojo: Boolean, verde: Boolean) {
    Column(
        modifier = Modifier.background(Color(0xFF12202B), RoundedCornerShape(10.dp)).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Luz(if (rojo) Color(0xFFE5483F) else Color(0xFF3A4650))
        Luz(Color(0xFF3A4650)) // amarillo: sin uso en tu circuito
        Luz(if (verde) Color(0xFF3DDC84) else Color(0xFF3A4650))
    }
}

@Composable
private fun Luz(color: Color) {
    Box(Modifier.size(20.dp).background(color, CircleShape))
}

// ---------- 3. Control de dispositivo (comandos reales a la placa) ----------
@Composable
fun ControlScreen(estado: EstadoPlaca?, errorPlaca: String?, esAdmin: Boolean) {
    val contexto = LocalContext.current
    val config = remember { ConfigPlaca(contexto) }
    val alcance = rememberCoroutineScope()
    var enviando by remember { mutableStateOf(false) }
    var respuesta by remember { mutableStateOf<String?>(null) }
    var respuestaEsError by remember { mutableStateOf(false) }
    var confirmarRojo by remember { mutableStateOf(false) }

    fun enviar(ruta: String) {
        enviando = true
        respuesta = null
        alcance.launch {
            when (val r = PlacaClient.enviarComando(config.ip, config.token, ruta)) {
                is ResultadoPlaca.Ok -> {
                    val accion = try {
                        JSONObject(r.datos).optString("accion", "")
                    } catch (e: JSONException) {
                        ""
                    }
                    respuesta = if (accion.isNotBlank()) "Acción confirmada: $accion" else "Comando enviado."
                    respuestaEsError = false
                }
                is ResultadoPlaca.Error -> {
                    respuesta = r.mensaje
                    respuestaEsError = true
                }
            }
            enviando = false
        }
    }

    val textoSemaforo = when {
        errorPlaca != null -> "Sin conexión"
        estado == null -> "—"
        estado.semaforo == "verde" -> "Verde"
        estado.semaforo == "rojo" -> "Rojo"
        else -> "Apagado"
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("Estado actual del semáforo", fontSize = 12.sp)
                Text(
                    textoSemaforo, fontSize = 26.sp, fontWeight = FontWeight.Bold,
                    color = if (errorPlaca != null) Rojo else Color.Unspecified
                )
                Text("Se lee de la placa en vivo. Modo prueba: no afecta el registro de infracciones.", fontSize = 13.sp)
            }
        }

        Button(
            onClick = { enviar("/test/verde") },
            enabled = !enviando,
            colors = ButtonDefaults.buttonColors(containerColor = Verde),
            modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(12.dp)
        ) { Text("Semáforo en verde", fontSize = 16.sp) }

        Button(
            onClick = { confirmarRojo = true },
            enabled = !enviando,
            colors = ButtonDefaults.buttonColors(containerColor = Rojo),
            modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(12.dp)
        ) { Text("Semáforo en rojo + bocina", fontSize = 16.sp) }

        OutlinedButton(
            onClick = { enviar("/test/apagar") },
            enabled = !enviando,
            modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(12.dp)
        ) { Text("Apagar todo", fontSize = 16.sp) }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("Respuesta de la placa", fontSize = 12.sp)
                when {
                    enviando -> Text("Enviando...")
                    respuesta != null -> Text(respuesta ?: "", color = if (respuestaEsError) Rojo else Verde)
                    else -> Text("Sin comandos enviados")
                }
            }
        }

        if (esAdmin) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Pruebas sin sensores (solo administrador)", fontWeight = FontWeight.Bold)
                    Text("Generan un resultado de prueba. En Monitoreo aparece marcado como simulado.", fontSize = 13.sp)
                    OutlinedButton(
                        onClick = { enviar("/test/evento/detuvo") },
                        enabled = !enviando,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Simular: se detuvo") }
                    OutlinedButton(
                        onClick = { enviar("/test/evento/infraccion") },
                        enabled = !enviando,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Simular: no se detuvo") }
                }
            }
        }

        Text(
            if (esAdmin) "Rol Administrador: acceso total, incluida la creación de cuentas."
            else "Rol Trabajador: monitorea y prueba el semáforo. No puede crear cuentas.",
            fontSize = 13.sp
        )
    }

    if (confirmarRojo) {
        AlertDialog(
            onDismissRequest = { confirmarRojo = false },
            title = { Text("Activar bocina") },
            text = { Text("Se encenderá el semáforo en rojo y sonará la bocina. ¿Continuar?") },
            confirmButton = {
                TextButton(onClick = {
                    confirmarRojo = false
                    enviar("/test/rojo")
                }) { Text("Activar") }
            },
            dismissButton = { TextButton(onClick = { confirmarRojo = false }) { Text("Cancelar") } }
        )
    }
}

// ---------- 4. Historial (conectado en tiempo real a Cloud Firestore) ----------
@Composable
fun HistorialScreen() {
    var filtro by remember { mutableIntStateOf(0) } // 0 todos, 1 se detuvo, 2 no se detuvo
    var eventos by remember { mutableStateOf<List<Evento>>(emptyList()) }
    var cargando by remember { mutableStateOf(true) }

    DisposableEffect(Unit) {
        val db = FirebaseFirestore.getInstance()
        val formatoFecha = SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault())

        val listener = db.collection("eventos")
            .orderBy("fechaHora", Query.Direction.DESCENDING)
            .addSnapshotListener { snapshots, error ->
                cargando = false
                if (error != null || snapshots == null) return@addSnapshotListener

                eventos = snapshots.documents.map { doc ->
                    val timestamp = doc.getTimestamp("fechaHora")
                    val fechaTexto = timestamp?.toDate()?.let { formatoFecha.format(it) } ?: "Recién registrado"
                    val seDetuvo = doc.getBoolean("seDetuvo") ?: false
                    val velocidad = doc.getDouble("velocidadCms") ?: 0.0

                    Evento(
                        fecha = fechaTexto,
                        seDetuvo = seDetuvo,
                        velocidadCms = velocidad
                    )
                }
            }

        onDispose {
            listener.remove()
        }
    }

    val lista = when (filtro) {
        1 -> eventos.filter { it.seDetuvo }
        2 -> eventos.filter { !it.seDetuvo }
        else -> eventos
    }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = filtro == 0, onClick = { filtro = 0 }, label = { Text("Todos") })
            FilterChip(selected = filtro == 1, onClick = { filtro = 1 }, label = { Text("Se detuvo") })
            FilterChip(selected = filtro == 2, onClick = { filtro = 2 }, label = { Text("No se detuvo") })
        }
        Spacer(Modifier.height(12.dp))

        when {
            cargando -> Text("Cargando historial...")
            lista.isEmpty() -> Text("Aún no hay registros en esta categoría.")
            else -> {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(lista) { e ->
                        Card(Modifier.fillMaxWidth()) {
                            Row(
                                Modifier.padding(16.dp).fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        if (e.seDetuvo) "SE DETUVO" else "NO SE DETUVO",
                                        color = if (e.seDetuvo) Verde else Rojo,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(e.fecha, fontSize = 13.sp)
                                }
                                Text("${e.velocidadCms} cm/s", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------- 5. Usuarios (solo administrador) ----------
@Composable
fun UsuariosScreen() {
    val contexto = LocalContext.current
    var nombre by remember { mutableStateOf("") }
    var correo by remember { mutableStateOf("") }
    var clave by remember { mutableStateOf("") }
    var rolNuevo by remember { mutableStateOf("trabajador") }
    var aviso by remember { mutableStateOf<String?>(null) }
    var avisoEsError by remember { mutableStateOf(false) }
    var cargando by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Nueva cuenta (trabajador o administrador)", fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = nombre, onValueChange = { nombre = it },
                    label = { Text("Nombre completo") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = correo, onValueChange = { correo = it },
                    label = { Text("Correo electrónico") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = clave, onValueChange = { clave = it },
                    label = { Text("Contraseña temporal (mínimo 8 caracteres)") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Rol", fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = rolNuevo == "trabajador", onClick = { rolNuevo = "trabajador" },
                        label = { Text("Trabajador") }
                    )
                    FilterChip(
                        selected = rolNuevo == "admin", onClick = { rolNuevo = "admin" },
                        label = { Text("Administrador") }
                    )
                }
                Text(
                    if (rolNuevo == "trabajador") "El trabajador ve Monitoreo, Control e Historial, pero no puede crear cuentas."
                    else "El administrador tiene acceso total, incluida la creación de cuentas.",
                    fontSize = 13.sp
                )
                aviso?.let { Text(it, fontSize = 14.sp, color = if (avisoEsError) Rojo else Verde) }
                Button(
                    onClick = {
                        val correoLimpio = correo.trim()
                        val nombreLimpio = nombre.trim()
                        when {
                            nombreLimpio.isBlank() -> { aviso = "Ingresa el nombre."; avisoEsError = true }
                            !android.util.Patterns.EMAIL_ADDRESS.matcher(correoLimpio).matches() ->
                            { aviso = "Ingresa un correo válido."; avisoEsError = true }
                            clave.length < 8 ->
                            { aviso = "La contraseña debe tener al menos 8 caracteres."; avisoEsError = true }
                            else -> {
                                cargando = true
                                aviso = null
                                crearCuentaConRol(contexto, nombreLimpio, correoLimpio, clave, rolNuevo) { error ->
                                    cargando = false
                                    if (error == null) {
                                        aviso = "Cuenta creada: $correoLimpio (${if (rolNuevo == "admin") "administrador" else "trabajador"})."
                                        avisoEsError = false
                                        nombre = ""; correo = ""; clave = ""
                                    } else {
                                        aviso = error
                                        avisoEsError = true
                                    }
                                }
                            }
                        }
                    },
                    enabled = !cargando,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(12.dp)
                ) { Text(if (cargando) "Creando..." else "Crear cuenta", fontSize = 16.sp) }
            }
        }
    }
}

fun crearCuentaConRol(
    context: Context,
    nombre: String,
    correo: String,
    clave: String,
    rol: String,
    onResultado: (String?) -> Unit
) {
    val secundaria = try {
        FirebaseApp.getInstance("secundaria")
    } catch (e: IllegalStateException) {
        FirebaseApp.initializeApp(context, FirebaseApp.getInstance().options, "secundaria")
    }
    val authSec = FirebaseAuth.getInstance(secundaria)

    authSec.createUserWithEmailAndPassword(correo, clave)
        .addOnSuccessListener { resultado ->
            val uid = resultado.user?.uid
            if (uid == null) {
                authSec.signOut()
                onResultado("No se pudo obtener el identificador de la cuenta.")
                return@addOnSuccessListener
            }
            FirebaseFirestore.getInstance().collection("usuarios").document(uid)
                .set(mapOf("correo" to correo, "nombre" to nombre, "rol" to rol))
                .addOnSuccessListener {
                    authSec.signOut()
                    onResultado(null)
                }
                .addOnFailureListener { e ->
                    android.util.Log.w("Usuarios", "No se pudo guardar el perfil", e)
                    authSec.signOut()
                    onResultado("La cuenta se creó, pero no se pudo guardar su perfil. Revisa tu conexión.")
                }
        }
        .addOnFailureListener { e ->
            android.util.Log.w("Usuarios", "No se pudo crear la cuenta", e)
            onResultado(
                when (e) {
                    is FirebaseAuthUserCollisionException -> "Ese correo ya está registrado."
                    is FirebaseAuthWeakPasswordException -> "La contraseña es muy débil."
                    is FirebaseAuthInvalidCredentialsException -> "El correo no es válido."
                    is FirebaseNetworkException -> "Sin conexión a internet."
                    else -> "No se pudo crear la cuenta. Intenta de nuevo."
                }
            )
        }
}

// =====================================================================
// Guardado de eventos reales en Cloud Firestore
// =====================================================================

fun guardarEventoEnFirestore(estado: EstadoPlaca) {
    if (estado.idEvento <= 0L || estado.ultimoSimulado) return

    val seDetuvo = when (estado.ultimoResultado) {
        "SE DETUVO" -> true
        "NO SE DETUVO" -> false
        else -> return
    }

    val db = FirebaseFirestore.getInstance()
    val docId = "${estado.bootId}_${estado.idEvento}"
    val docRef = db.collection("eventos").document(docId)

    docRef.get().addOnSuccessListener { snapshot ->
        if (!snapshot.exists()) {
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: ""
            val datos = hashMapOf(
                "bootId" to estado.bootId,
                "idEvento" to estado.idEvento,
                "seDetuvo" to seDetuvo,
                "resultado" to estado.ultimoResultado,
                "velocidadCms" to estado.ultimaVelocidadCMS,
                "simulado" to false,
                "fechaHora" to FieldValue.serverTimestamp(),
                "registradoPorUid" to uid
            )
            docRef.set(datos)
        }
    }
}

// =====================================================================
// Conexión con la placa Arduino (HTTP por WiFi)
// =====================================================================

data class EstadoPlaca(
    val distanciaCM: Int,
    val autoEnRango: Boolean,
    val touch: Boolean,
    val ultimoResultado: String,
    val ultimaVelocidadCMS: Double,
    val semaforo: String,
    val idEvento: Long,
    val bootId: Long,
    val ultimoSimulado: Boolean
)

sealed class ResultadoPlaca<out T> {
    data class Ok<T>(val datos: T) : ResultadoPlaca<T>()
    data class Error(val mensaje: String) : ResultadoPlaca<Nothing>()
}

class ConfigPlaca(context: Context) {
    private val prefs = context.getSharedPreferences("placa", Context.MODE_PRIVATE)

    var ip: String
        get() = prefs.getString("ip", "") ?: ""
        set(valor) { prefs.edit().putString("ip", valor).apply() }

    var token: String
        get() = prefs.getString("token", "") ?: ""
        set(valor) { prefs.edit().putString("token", valor).apply() }
}

object PlacaClient {

    suspend fun obtenerEstado(ip: String, token: String): ResultadoPlaca<EstadoPlaca> {
        return when (val r = pedir(ip, token, "/estado")) {
            is ResultadoPlaca.Error -> r
            is ResultadoPlaca.Ok -> try {
                val o = JSONObject(r.datos)
                ResultadoPlaca.Ok(
                    EstadoPlaca(
                        distanciaCM = o.getInt("distanciaCM"),
                        autoEnRango = o.getBoolean("autoEnRango"),
                        touch = o.getBoolean("touch"),
                        ultimoResultado = o.getString("ultimoResultado"),
                        ultimaVelocidadCMS = o.getDouble("ultimaVelocidadCMS"),
                        semaforo = o.optString("semaforo", "apagado"),
                        idEvento = o.optLong("idEvento", 0),
                        bootId = o.optLong("bootId", 0),
                        ultimoSimulado = o.optBoolean("ultimoSimulado", false)
                    )
                )
            } catch (e: JSONException) {
                android.util.Log.w("Placa", "Respuesta inesperada", e)
                ResultadoPlaca.Error("La placa respondió algo inesperado.")
            }
        }
    }

    suspend fun enviarComando(ip: String, token: String, ruta: String): ResultadoPlaca<String> =
        pedir(ip, token, ruta)

    private suspend fun pedir(ip: String, token: String, ruta: String): ResultadoPlaca<String> =
        withContext(Dispatchers.IO) {
            val host = ip.trim().removePrefix("http://").trimEnd('/')
            if (host.isBlank()) return@withContext ResultadoPlaca.Error("Falta configurar la IP de la placa.")
            if (token.isBlank()) return@withContext ResultadoPlaca.Error("Falta configurar el token de la placa.")

            var conexion: HttpURLConnection? = null
            try {
                val url = URL("http://$host$ruta?t=${URLEncoder.encode(token, "UTF-8")}")
                conexion = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 2500
                    readTimeout = 3000
                    requestMethod = "GET"
                }
                when (val codigo = conexion.responseCode) {
                    200 -> ResultadoPlaca.Ok(conexion.inputStream.bufferedReader().use { it.readText() })
                    401 -> ResultadoPlaca.Error("Token incorrecto.")
                    else -> ResultadoPlaca.Error("La placa respondió con el código $codigo.")
                }
            } catch (e: SocketTimeoutException) {
                ResultadoPlaca.Error("La placa no responde. Revisa la IP y que estés en su red WiFi.")
            } catch (e: IOException) {
                android.util.Log.w("Placa", "No se pudo conectar", e)
                ResultadoPlaca.Error("No se pudo conectar con la placa.")
            } finally {
                conexion?.disconnect()
            }
        }
}

@Composable
fun PlacaCard() {
    val contexto = LocalContext.current
    val config = remember { ConfigPlaca(contexto) }
    var ip by remember { mutableStateOf(config.ip) }
    var token by remember { mutableStateOf(config.token) }
    var mostrarDialogo by remember { mutableStateOf(false) }
    var mensaje by remember { mutableStateOf<String?>(null) }
    var esError by remember { mutableStateOf(false) }
    var probando by remember { mutableStateOf(false) }
    val alcance = rememberCoroutineScope()

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Dispositivo", fontSize = 12.sp)
            Text("Arduino UNO R4 WiFi", fontWeight = FontWeight.Bold)
            Text(if (ip.isBlank()) "IP sin configurar" else "IP $ip", fontSize = 13.sp)
            mensaje?.let { Text(it, fontSize = 13.sp, color = if (esError) Rojo else Verde) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { mostrarDialogo = true }) { Text("Configurar") }
                Button(
                    onClick = {
                        probando = true
                        mensaje = null
                        alcance.launch {
                            val r = PlacaClient.obtenerEstado(ip, token)
                            probando = false
                            when (r) {
                                is ResultadoPlaca.Ok -> {
                                    mensaje = "Conectado. Distancia: ${r.datos.distanciaCM} cm · Último resultado: ${r.datos.ultimoResultado}"
                                    esError = false
                                }
                                is ResultadoPlaca.Error -> {
                                    mensaje = r.mensaje
                                    esError = true
                                }
                            }
                        }
                    },
                    enabled = !probando
                ) { Text(if (probando) "Probando..." else "Probar conexión") }
            }
        }
    }

    if (mostrarDialogo) {
        var ipTemp by remember { mutableStateOf(ip) }
        var tokenTemp by remember { mutableStateOf(token) }
        AlertDialog(
            onDismissRequest = { mostrarDialogo = false },
            title = { Text("Conexión con la placa") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = ipTemp, onValueChange = { ipTemp = it },
                        label = { Text("IP de la placa") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = tokenTemp, onValueChange = { tokenTemp = it },
                        label = { Text("Token") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("La IP aparece en el Monitor Serie de la placa y cambia si se reinicia.", fontSize = 12.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    ip = ipTemp.trim().removePrefix("http://").trimEnd('/')
                    token = tokenTemp.trim()
                    config.ip = ip
                    config.token = token
                    mensaje = null
                    mostrarDialogo = false
                }) { Text("Guardar") }
            },
            dismissButton = { TextButton(onClick = { mostrarDialogo = false }) { Text("Cancelar") } }
        )
    }
}