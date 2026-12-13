# Bitácora de avances

Cada parte se cierra con un commit y una etiqueta (`parte-0`, `parte-1`, ...).

## Resumen

| Parte | Tema | Estado |
|---|---|---|
| 0 | Mockup de la app (pantallas y navegación) | Hecho |
| 1 | Proyecto base y Firebase | Hecho |
| 2 | Login con Firebase, roles y gestión de usuarios | Hecho |
| 3 | Conexión con la placa (monitoreo y control) | Pendiente |
| 4 | Historial en Firestore en tiempo real | Pendiente |
| 5 | Seguridad (ISO 27400) y pruebas | Pendiente |
| 6 | Demostración y entrega | Pendiente |

---

## Parte 0 – Mockup


**Qué se hizo**
- Se diseñaron las pantallas Login, Monitoreo, Control, Historial y Usuarios.
- Hay dos versiones por rol: el administrador tiene 4 pestañas (Monitoreo, Control, Historial y Usuarios) y el trabajador 3 (sin Usuarios).
- Se armó un esqueleto en Jetpack Compose con datos de ejemplo.
- Crear cuentas es una opción solo del administrador. El trabajador queda atento al Monitoreo.

**Evidencia:** [capturas en `docs/img/`, por ejemplo `![Login](img/login.png)`]

---

## Parte 1 – Proyecto base y Firebase

**Qué se hizo**
- [x] Repositorio en GitHub, con README, bitácora y `.gitignore` (excluye `google-services.json`, `local.properties` y `.idea/`).
- [x] Proyecto Android (Empty Activity, Compose, Kotlin) conectado al repositorio.
- [x] Proyecto creado en Firebase y app Android registrada (`com.example.deteccion_pare`).
- [x] `google-services.json` agregado en `app/`, sin subirlo al repositorio.
- [x] Plugin de Google Services y dependencias de Firebase Auth y Firestore (BoM 34.19.0).
- [x] Authentication con correo y contraseña activado.
- [x] Firestore creado y cuenta de administrador inicial registrada en la colección `usuarios`.

**Decisiones y justificación**
- **Firebase Authentication:** gestiona las credenciales de forma segura sin guardar contraseñas propias, escala sin configurar un servidor y es fácil de integrar con Kotlin.
- **Firestore:** permite consultar los datos desde varios teléfonos y en tiempo real, y se protege con reglas por rol. SQLite no habría permitido ver el historial desde un segundo dispositivo.
- **Cuenta admin inicial creada a mano** desde la consola, porque crear cuentas es una opción solo del administrador.

**Cómo se probó**
- La compilación termina con `BUILD SUCCESSFUL`.
- En Logcat aparece `FirebaseApp: Device unlocked: initializing all Firebase APIs for app [DEFAULT]`.
- El usuario admin y su documento `usuarios/{UID}` existen en la consola de Firebase.

**Problemas encontrados**
- **Incompatibilidad de Kotlin:** con el BoM 35.1.0, `firebase-auth 25.0.0` estaba compilado con una versión de Kotlin más nueva (metadata 2.4.0) que la del proyecto (2.2.0). Se resolvió bajando el BoM a 34.19.0, que usa Auth 24.2.0.
- **Git rechazó el primer `push`** (`non-fast-forward`): el repositorio de GitHub ya tenía un commit inicial. Se resolvió con `git pull origin main --allow-unrelated-histories --no-rebase`, sin forzar el push.
- **Proyecto abierto desde una copia fuera del repositorio** (carpeta Descargas). Se retomó el trabajo en la carpeta del repositorio.
- **Error al cargar documentos en la consola de Firestore:** afectaba solo a la visualización, no a los datos.
- **Depuración USB bloqueada** en el teléfono Samsung por el *Bloqueador automático*. Se desactivó para poder instalar la app.

---

## Parte 2 – Login con Firebase, roles y gestión de usuarios

**Qué se hizo**
- Login con Firebase Authentication (correo y contraseña), con mensajes de error.
- La sesión se mantiene al cerrar la app. El botón **Salir** cierra la sesión en Firebase.
- Lectura del rol del usuario desde Firestore (`usuarios/{UID}`, campo `rol`).
- Barra inferior según el rol: el administrador ve 4 pestañas y el trabajador 3, sin Usuarios.
- Pestaña **Usuarios** (solo administrador): crea cuentas de trabajador o administrador.
    - Valida nombre, formato del correo y contraseña de mínimo 8 caracteres.
    - Crea el usuario con una **segunda instancia de Firebase** para que el administrador no pierda su sesión.
    - Guarda el perfil (`correo`, `nombre`, `rol`) en Firestore.
    - Distingue errores: correo ya registrado, contraseña débil, correo inválido y falta de conexión.

**Decisiones y justificación**
- **Mensaje de error genérico** en el login ("Correo o contraseña incorrectos") para no revelar si un correo está registrado.
- **Rol leído de Firestore:** permite cambiarlo sin tocar la app.
- **Segunda instancia de Firebase** para crear cuentas: evita que el administrador quede dentro de la cuenta recién creada. Es más simple que Cloud Functions y no requiere facturación.

**Cómo se probó**

| Prueba | Resultado |
|---|---|
| Login con campos vacíos | Correcto: "Ingresa correo y contraseña." |
| Login con contraseña incorrecta | Correcto: "Correo o contraseña incorrectos." |
| Login con credenciales correctas del administrador | Correcto: entra a la pantalla principal |
| Entrar como administrador | Correcto: 4 pestañas y etiqueta "Administrador" |
| Entrar como trabajador | Correcto: 3 pestañas, sin Usuarios, y etiqueta "Trabajador" |
| Crear un trabajador desde la app | Correcto: aparece en Authentication y en Firestore |
| Mantener sesión al cerrar y abrir la app / botón Salir | [confirmar resultado] |
| Validaciones del formulario y correo repetido | [confirmar resultado] |

**Evidencia:** [capturas de las dos barras inferiores y del formulario de Usuarios en `docs/img/`]

**Problemas encontrados**
- **Rol guardado como `Admin`** en Firestore, y la app esperaba `admin`. Se corrigió el dato y la lectura pasó a ignorar mayúsculas y espacios (`trim().lowercase()`).
- **Íconos de la barra inferior sin resolver** (`Unresolved reference 'Icons'`): la librería de íconos no estaba disponible. Se usó una barra solo con texto.
- **Línea `package` con un punto de más** al pegar el código, que daba un error de sintaxis.
- **App antigua instalada en el teléfono:** tras perderse la conexión con el dispositivo (`No target device found`), se veía la versión anterior. Se resolvió reconectando el teléfono y volviendo a instalar.

---

## Seguridad (ISO 27400): estado actual

**Medidas aplicadas**
- **Cifrado de credenciales:** las contraseñas las gestiona Firebase Authentication, y no se guardan en Firestore ni en el código.
- **Conexión segura:** la comunicación de la app con Firebase usa TLS.
- **Control de acceso:** roles `admin` y `trabajador` guardados en Firestore. La interfaz oculta lo que el trabajador no debe usar.
- **Datos sensibles fuera del repositorio:** `google-services.json` está en `.gitignore`.
- **Mensajes de error genéricos** en el login.
- **Contraseña mínima de 8 caracteres** al crear cuentas.

**Pendiente**
- Reglas de Firestore por rol: hoy están en modo de prueba, que vence a los 30 días de su creación. Ocultar pestañas no protege los datos, la protección real serán las reglas.
- Comunicación con la placa: el tramo app-placa usa HTTP sin cifrar. Se evaluará una red WiFi propia con WPA2 o WPA3 y un token en cada comando.

---

## Parte 3 – Conexión con la placa (monitoreo y control)

**Qué se hizo:** ...
**Decisiones y justificación:** ...
**Cómo se probó:** ...
**Problemas encontrados:** ...

## Parte 4 – Historial en Firestore en tiempo real

**Qué se hizo:** ...
**Decisiones y justificación:** ...
**Cómo se probó:** ...
**Problemas encontrados:** ...

## Parte 5 – Seguridad (ISO 27400) y pruebas

**Qué se hizo:** ...
**Decisiones y justificación:** ...
**Cómo se probó:** ...
**Problemas encontrados:** ...

## Parte 6 – Demostración y entrega

**Qué se hizo:** ...