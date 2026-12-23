# ChessHint

App de Android que lee el tablero de la pantalla y dibuja una flecha con la mejor jugada de Stockfish.
No toca la app de Chess.com ni su red: solo captura pantalla (MediaProjection), reconoce piezas por plantillas
aprendidas de tu propio tema de piezas, y pinta un overlay.

v0.8 (by chavixq). La v0.8 es la v0.7 más UNA sola cosa: el modo 💎 Brillante. Estado real: el código Kotlin se compiló con el compilador oficial contra Android 34 y las pruebas
unitarias de la lógica pasan en JVM; NO se ha probado Gradle/AGP, el icono, el panel en pantalla ni nada en un móvil.
Ver "Qué hay que verificar".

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
3. En la pestaña 🎮 del panel: "Auto" busca el tablero (marco verde unos segundos; se dibuja por fuera del tablero y se oculta al capturar).
   Si no lo encuentra, usa "Tablero" y arrastra de la esquina superior izquierda a la inferior derecha.
4. Pulsa "Aprender": lee las piezas de la posición inicial y detecta tu color mirando la imagen (si no puede, usa "Abajo").
5. Juega. Cuando sea tu turno aparece la flecha rosa (círculo cian en la casilla de origen). El turno se deduce de quién movió; "Turno" lo corrige.

El panel se coloca solo junto al tablero (arriba o abajo, nunca encima) y se pliega a la cabecera si no cabe; arrastra el título (solo vertical) o tócalo para plegarlo.
Si lo pones encima del tablero la app no captura (muestra un aviso) en vez de leerse a sí misma; al pulsar Aprender/Foto se aparta sola.
Si cambias de tema de piezas o tablero, repite "Aprender".

## Qué cambia en la v0.7 (solo bugfixes)

- El lector reconoce las piezas por su silueta, no por el color de la casilla: antes una torre blanca sobre casilla clara se parecía más a la torre negra
  que a la blanca en casilla oscura, y las casillas resaltadas (última jugada, jaque) se leían mal. Hay que pulsar "Aprender" una vez tras actualizar
  (las plantillas viejas se descartan).
- El panel no se oculta nunca para capturar (era el parpadeo) y no tapa el tablero.
- La flecha ya no parpadea: se vigila el tablero sin quitarla y solo se oculta si algo cambió.
- Si el rey que no mueve aparece en jaque, el turno estaba mal: se corrige solo en lugar de aconsejar al bando equivocado.

## Modos (pestaña ⚙️): solo uno activo a la vez

- 🎯 Normal: mejor jugada de Stockfish.
- 📊 ELO: Stockfish con `UCI_LimitStrength`/`UCI_Elo` (1320–3190, escala de Stockfish, NO la de Chess.com). Presets y ±50.
- 🎭 Estrategia: Ataque, Posicional, Cambios, Gambito (libro: Rey, Danés, Evans, Escocés, Smith-Morra, Dama, Blackmar-Diemer; Budapest, Albin, Englund, Letón; luego sacrificios razonables) y Ahogado (si vas peor busca un rey ahogado inmediato; si vas ganando evita ahogar sin querer).
- 👤 Jugadores: Magnus, Fischer, Hikaru, Tal, Capablanca, Karpov, Kasparov. Es una caricatura: Stockfish propone varias jugadas casi igual de buenas y unas reglas hechas a mano (capturas, jaques, sacrificios, cambios, desarrollo…) eligen la que encaja con el estilo. No está aprendido de sus partidas.
- 💎 Brillante (cazador): analiza 10 líneas y busca un sacrificio real (pierdes al menos 2 puntos de material según un intercambio estático en la casilla de llegada)
  que el motor mantiene a ≤40 cp de la mejor jugada, sin ser una jugada perdedora (≥ -60 cp) y sin que ya estuvieras ganando claramente (torre o más de ventaja, o evaluación > +700 sin mate).
  Si la hay, la flecha sale DORADA con el aviso ¡BRILLANTE!; si no, muestra la mejor jugada normal (flecha rosa). Es una aproximación propia: no es la clasificación de Chess.com
  (sus umbrales no son públicos) y solo ve sacrificios de la pieza que se mueve (no los que dejan colgada otra pieza). No hay brillantes en todas las jugadas: en muchas posiciones no existe ninguno.
- ⏱ Análisis: 0.6 / 1.2 / 2.5 s por jugada (más tiempo = más precisa).

## Foto de diagnóstico

Botón "📸 Foto": guarda `chesshint-foto.png` (recorte del tablero) y `chesshint-foto.txt` (lo que entendió la app) en
`Android/data/dev.chavix.chesshint/files/` (se abre con MT Manager + Shizuku). Útil si la lectura da error.

## Marca

Colores y textos en `Brand.kt`; el icono son los vectores de `res/drawable/ic_launcher_*.xml` (caballo original, no es ningún logo de terceros).

## Limitaciones conocidas

- Si la lectura sale imposible (por ejemplo falta un rey) se repara con las distancias a las plantillas; si aun así es inválida, el panel muestra el motivo y las piezas leídas, y tras unos 2 s se vuelve a buscar el tablero.
- Turno por conteo de cambios; enroque y captura al paso se estiman (FEN aproximado, en passant siempre "-").
- Solo vertical, una resolución fija: si rotas la pantalla vuelve a pulsar Auto o Tablero.
- Auto asume un tablero que ocupa al menos el 80% del ancho de la pantalla; solo probado con imágenes sintéticas.
- El APK de debug se firma con la clave fija app/debug.keystore (pública a propósito): desde la v4 se puede actualizar encima sin desinstalar. Pasar de una versión anterior a la v4 sí exige desinstalar una vez.
- Shizuku/root no se usan; no hacen falta para este enfoque.
- El gambito y el ahogado dependen de que el rival se ponga en esas líneas; el modo ahogado solo ve ahogados a una jugada.

## Qué hay que verificar (nada de esto se ha podido ejecutar)

- Que compila (Kotlin 2.0.20, AGP 8.5.2, Gradle 8.9).
- `Image.planes[0].buffer` -> `copyPixelsFromBuffer` sin excepción de tamaño en tu dispositivo.
- Que ejecutar `libstockfish.so` desde nativeLibraryDir funciona en tu versión de Android.
- Que ocultar la flecha ~150 ms para capturar no parpadea de forma molesta y que la lectura es estable.
- Que el reconocimiento distingue todas las piezas con tu tema; los puntos de movimientos legales y los
  resaltados de Chess.com pueden meter ruido.
