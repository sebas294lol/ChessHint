# ChessHint

App de Android que lee el tablero de la pantalla y dibuja una flecha con la mejor jugada de Stockfish.
No toca la app de Chess.com ni su red: solo captura pantalla (MediaProjection), reconoce piezas por plantillas
aprendidas de tu propio tema de piezas, y pinta un overlay.

NO COMPILADO NI PROBADO. Ver "Qué hay que verificar".

## Compilar desde el móvil (GitHub Actions)

1. Crea un repositorio en GitHub y sube TODO el contenido de esta carpeta, incluida la carpeta oculta `.github`.
2. Pestaña Actions -> "build-apk" -> Run workflow.
3. Al terminar, descarga el artefacto `ChessHint-debug-apk`, descomprímelo e instala `app-debug.apk`.

El workflow compila Stockfish para arm64 y lo copia como `app/src/main/jniLibs/arm64-v8a/libstockfish.so`.
Esa receta de Stockfish no se ha ejecutado nunca. Si falla, pon tu propio binario arm64 de Stockfish con ese
nombre y borra el paso "Build Stockfish" de `.github/workflows/build.yml`.

Con Android Studio: abre la carpeta, deja el `.so` en la ruta de arriba y ejecuta `gradle :app:assembleDebug`.

## Uso

1. Abre ChessHint -> "Permiso de superposición" -> concédelo -> "Iniciar" -> acepta la captura.
2. Abre Chess.com en una partida NUEVA (posición inicial en pantalla), en vertical.
3. En el panel flotante pulsa "Auto": busca el tablero en la pantalla y lo enmarca en verde unos segundos.
   Si no lo encuentra o el marco no coincide, usa "Tablero" y arrastra de la esquina superior izquierda a la inferior derecha.
4. Pon "Abajo: Blancas/Negras" según tu color. Pulsa "Aprender" (lee las piezas de la posición inicial).
5. Juega. Cuando sea tu turno aparece la flecha. El turno se deduce de quién movió; "Turno" lo corrige si se desincroniza.

Mueve el panel (arrastra el asa gris, solo en vertical; tócala para plegarlo). Si tapa el tablero, la app lo oculta un instante en cada captura (puede parpadear): mejor déjalo fuera.
Si cambias de tema de piezas o tablero, repite "Aprender".

## Limitaciones conocidas

- Turno por conteo de cambios; enroque y captura al paso se estiman (FEN aproximado, en passant siempre "-").
- Solo vertical, una resolución fija: si rotas la pantalla vuelve a pulsar Auto o Tablero.
- Auto asume un tablero que ocupa al menos el 80% del ancho de la pantalla; solo probado con imágenes sintéticas.
- El APK de debug se firma con la clave fija app/debug.keystore (pública a propósito): desde la v4 se puede actualizar encima sin desinstalar. Pasar de una versión anterior a la v4 sí exige desinstalar una vez.
- Shizuku/root no se usan; no hacen falta para este enfoque.

## Qué hay que verificar (nada de esto se ha podido ejecutar)

- Que compila (Kotlin 2.0.20, AGP 8.5.2, Gradle 8.9).
- `Image.planes[0].buffer` -> `copyPixelsFromBuffer` sin excepción de tamaño en tu dispositivo.
- Que ejecutar `libstockfish.so` desde nativeLibraryDir funciona en tu versión de Android.
- Que ocultar la flecha ~150 ms para capturar no parpadea de forma molesta y que la lectura es estable.
- Que el reconocimiento distingue todas las piezas con tu tema; los puntos de movimientos legales y los
  resaltados de Chess.com pueden meter ruido.
