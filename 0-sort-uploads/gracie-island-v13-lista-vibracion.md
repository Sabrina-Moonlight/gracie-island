# Lista — gracie island

## Pedidos
### 16. La vibración no sigue la del sistema (v13)
- **Pedido:** «la vibración falla como que no sigue la del sistema sigue una propia de la app que no me gusta y arriba no veo iconos cortados».
- **Resultado final:** al notificar, vibra como el teléfono (ritmo e intensidad del sistema), no con un estilo propio de la app. Iconos cortados: no le pasa (nada que hacer).
- **Estado:** hecho en código (v13); falta compilar y probar.
### 15. «sigue»: número de notificaciones (parte del plan)
- **Resultado final:** a la derecha de la isla pequeña, cuántas notificaciones hay de la misma app; cuenta las ocultas por la pausa de 5 s; baja o desaparece al descartarlas.
- **Estado:** hecho en código (v12); falta compilar y probar.
### 14. Sin barritas, seguir
- **Pedido:** «no, sabes que creo no mejor. omite eso de las barritas y sigue».
- **Resultado final:** barritas descartadas; siguiente parte: deslizar para cambiar canción (isla pequeña y burbuja de música): izquierda anterior, derecha siguiente, solo mientras suena; en pausa o sin música, como antes.
- **Estado:** hecho en código (v11); falta compilar y probar.
### 13. «sigue» tras el círculo: español (parte 1 del plan)
- **Resultado final:** se puede elegir Español en la app y todo sale en español, sin variables rotas.
- **Estado:** hecho en código (v10); falta compilar y probar.
### 12. ÚLTIMO PASO: ponerse al día con la app original
- **Pedido:** como último paso de todo, revisar que la app sea igual a la original: su app de gracie está desactualizada; la suya corrige cosas de la original y agrega muchas nuevas. Quiere las actualizaciones de la original manteniendo sus mejoras. Revisar archivo por archivo y carpeta por carpeta qué trae de nuevo y qué hacer. Cuando toque hacerlo, ESCRIBIRLO EN MAYÚSCULAS. Pidió "que esta sea la v9".
- **Resultado final:** cada archivo de la original comparado; novedades incorporadas; ninguna mejora suya perdida.
- **Estado:** pendiente (al final). Falta la app original.
### 10. Volver a mostrar el círculo de progreso de descargas
- **Pedido:** antes la app mostraba un círculo de progreso al descargar; se quitó porque la entendí mal. Lo quiere de vuelta. Cuando el progreso es indefinido se veía como un círculo plano, sin animación; quiere que al menos tenga una animación de "cargando". Ella dará la app original para esto, y quiere ver gráficamente el círculo con la animación indefinida.
- Pegó además un comentario en inglés de otra persona: quería cierto tamaño de isla, pero la cámara (agujero) tapa la rueda de progreso cuando hay varias notificaciones; la función lo resolvería y además ocupa menos espacio. Agradece la app.
- **Resultado final:** círculo en descargas; con porcentaje avanza, sin porcentaje gira/anima; la cámara no lo tapa con varias notificaciones (suposición: el comentario va con este pedido). Muestra aprobada antes de programar.
- Historia: eligió A (derecha, como la original); no quiso el círculo indefinido; de 4 opciones le gustó la 1, que se veía «bug»; aprobó la corregida («sip así, sigue»).
- **Estado:** hecho en código (v09); falta compilar y probar.
### 11. Dos condiciones para el plan
- Música en círculo aparte (aplicado al deslizar, v11). Barritas con muestra previa: DESCARTADAS por ella tras ver las muestras.
### 9. Plan de ideas nuevas
- **Pedido:** pegó una lista de ideas de GitHub (issue #72 de EvanKoe/expressive-cutout) y preguntó cuáles agregaría. Recordó las barritas de música de esa lista. Pide crear el plan para hacer todo lo que mencioné primero, y dice que luego agregará un par de cosas.
- **Resultado final:** plan por partes (abajo); cada parte funciona y se entrega sola.
- **Estado:** plan hecho; sin código. Esperando sus cosas extra y que diga que empiece.
### 8. Permiso automático con Shizuku
- **Pedido:** su isla tiene permiso con Shizuku; que el permiso para la batería de audífonos se ponga solo.
- **Resultado final:** con Shizuku activo, “Dispositivos cercanos” queda concedido sin tocar nada.
- **Estado:** hecho en código; falta compilar y probar.
### 7. Batería de AirPods / audífonos Bluetooth
- **Pedido:** mostrar la batería de sus AirPods o su aparato Bluetooth. Con la isla vacía (sin notificaciones ni nada), cada vez que baje (cree que de 10 en 10%, ej. 90 → 80) mostrar un aviso como una notificación normal, con audífonos y porcentaje. Si ya está en 30%, que se quede en la isla como icono con el porcentaje al lado.
- **Resultado final:** aviso en cada bajada de 10% con la isla libre; desde 30% o menos queda fijo; al desconectar desaparece.
- **Estado:** hecho en código; falta compilar y probar (depende de que el teléfono reciba la batería).
### 6. Pausa para notificaciones seguidas de la misma app
- **Pedido:** (escrito en inglés) Cuando una app manda muchas notificaciones seguidas (ej. un grupo de chat), no quiere una por cada mensaje. Pausa por app, ej. 5 s: 1.º mensaje se muestra; los de 1, 2... segundos después no muestran notificación ni ventana emergente; el que llega 5 s después sí. No le importa: puede ver el detalle en las notificaciones del sistema o abriendo la app. Es para que no sea tan molesto.
- **Resultado final:** por app, como mucho una notificación en la isla cada 5 s; las demás siguen en la lista del teléfono.
- **Estado:** hecho en la isla; falta compilar y probar. La ventana emergente y el sonido propios de Android no los controla este cambio.
### 5. Espera de 5 s y barra de progreso interactiva
- **Pedido:** 15 s es mucho: que sean como 5 s. En el reproductor expandido, poder tocar y arrastrar la barra de progreso para adelantar o retroceder la canción; antes solo mostraba el avance.
- **Resultado final:** tocar o arrastrar cambia la posición de la canción; el reproductor espera 5 s desde que suelta y no se cierra mientras arrastra.
- **Estado:** hecho en código; falta compilar y probar.
### 4. Que el reproductor expandido no se cierre mientras elige canción
- **Pedido:** En el reproductor expandido, al pasar a la siguiente canción y no decidirse, la isla se cierra sola después de un momento y no le da tiempo. Que al abrirlo no se cierre solo si está cambiando de canciones.
- **Resultado final:** mientras toca los controles sigue abierto; cada toque reinicia la espera y hay al menos 5 s desde el último toque (antes 15; ver pedido 5). Si no lo toca, se cierra como antes.
- **Estado:** hecho en código; falta compilar y probar.
### 3. Portada al pasar de canción en el reproductor expandido
- **Pedido:** Al dar a "siguiente canción" con el reproductor expandido: (a) la portada del fondo de la expansión se ve pixelada un momento; (b) si hay otra cosa en segundo plano en pausa, se pone un momento ese fondo y no el de la canción que sigue; (c) la portada, cuando es la imagen de la carátula, también aparece pixelada.
- **Resultado final:** al pasar de canción la carátula y el fondo se ven nítidos y nunca aparece lo de la app en pausa.
- **Estado:** hecho en código; falta compilar y probar.
### 2. Música siempre en la burbuja de "dividir la isla"
- **Pedido:** La app tiene la opción de dividir la isla cuando llega una notificación nueva. Mientras un audio o música se reproduce, que se ponga en esa burbuja y esté siempre ahí mientras suene algo. Donde está ahora (la isla principal) se pone el icono que ella puso en la configuración, y las notificaciones llegan a esa principal.
- **Resultado final:** con la división activada y algo sonando: música en la burbuja; principal con su icono; una notificación usa la principal sin quitar la música; al terminar vuelve el icono. Tocar la burbuja abre el reproductor y al cerrarlo vuelve a la burbuja. Al cerrarse la sesión de audio desaparece la burbuja.
- **Estado:** hecho en código; falta compilar y probar.

### 1. Nueva animación del aro de la portada
- Hecho (v01), aprobada en muestra; sin confirmar en el teléfono. Acelera, se estira, frena sin pausa y se encoge; bolitas en el centro del hueco, alternando, con la misma frecuencia.

## Proyecto
App Android, Kotlin y Jetpack Compose. versionName 0.5.0. En `overlay/`: `IslandOverlayController.kt` (qué va en cada hueco), `DynamicIsland.kt` (dibujo), `IslandSatellite.kt` (burbuja), `AlbumRingMotion.kt` (aro).

## Hecho
- v01: aro. v02: música en la burbuja. v03: portada nítida. v04: `gracie-island-v04-fix-player-abierto.zip` (incluye todo lo anterior). v05: `gracie-island-v05-feat-barra-deslizable.zip` (incluye todo lo anterior). v06: `gracie-island-v06-feat-pausa-notificaciones.zip` (incluye todo lo anterior). v07: `gracie-island-v07-feat-bateria-audifonos.zip` (incluye todo lo anterior). v08: `gracie-island-v08-feat-permiso-shizuku.zip` (incluye todo lo anterior). v09: `gracie-island-v09-feat-circulo-descarga.zip` (incluye todo lo anterior). v10: `gracie-island-v10-feat-espanol.zip` (incluye todo lo anterior). v11: `gracie-island-v11-feat-deslizar-cancion.zip` (incluye todo lo anterior). v12: `gracie-island-v12-feat-contador.zip` (incluye todo lo anterior).

## Pendiente
Plan del pedido 9, en este orden (una parte por entrega):
- Barritas de música: DESCARTADAS por ella (no hacer; la condición de muestra del pedido 11 queda sin efecto).
- Vibración: hecha en v13. Iconos cortados: no le pasa.
- Falta que ella pase la versión más nueva de la original (la recibida, 0.4.2-beta, es anterior a la suya).
ÚLTIMO (pedido 12): PONERSE AL DÍA CON LA APP ORIGINAL, archivo por archivo, conservando las mejoras de ella. Avisarle en MAYÚSCULAS al empezar.

Además: cosas que ella va a agregar.

## Decisiones y suposiciones
- v13: patrón = el del canal de la app si tiene (igual que haría el sistema); si no, `config_defaultNotificationVibePattern` del teléfono; respaldo 0-250-250-250. Sin amplitudes: la intensidad la pone el sistema. Se supuso que la queja es la vibración al notificar (la del toque ya usa la del sistema).
- v12: se muestra desde 2 (con 1 no hay número), tope «99+»; cuenta mensajes agrupados de chats. No sale junto a música, llamada, temporizador ni barra de progreso.
- v10: español neutro latino con «tú» («Audífonos»). Nombre de la app sin traducir.
- "Que esta sea la v9": se entendió que esta lista y la próxima entrega son v09.
- Riesgo: la original nueva puede traer ya cosas del plan (ej. español). Conviene mirar eso antes de programarlas.
- v07: evento `HEADPHONE_BATTERY` en el grupo Audífonos (se puede apagar). Solo dispositivos Bluetooth de audio. Usa el aviso oculto `BATTERY_LEVEL_CHANGED`; pide `BLUETOOTH_CONNECT` al abrir la app. La primera lectura no avisa salvo que sea 30% o menos. No hay lectura hasta que el sistema mande un cambio. Si la isla está ocupada (también por música sin dividir), el aviso se omite; el fijo espera. Una sola batería por aparato (no izquierda/derecha/estuche).
- v06: 5 s fijos (`APP_COOLDOWN_MS`), sin ajuste en la app (se ofreció agregarlo). Cuenta desde la última mostrada. Es por app, no por chat. Silenciosas y sonoras cuentan aparte. No aplica a llamadas, temporizadores, descargas ni barras de progreso.
- v05: si la app de música no declara `ACTION_SEEK_TO` o no da duración, la barra solo muestra. El área táctil incluye los márgenes de la barra (unos 28 dp). Tras soltar, se mantiene la posición elegida hasta que responde la app (máx. 1,5 s).
- v04: 5 s mínimos tras el último toque (`PLAYER_IN_USE_COLLAPSE_MS`); si su ajuste de cierre es mayor, manda el suyo. Cuenta cualquier toque dentro del reproductor. Botones físicos o de audífonos no cuentan.
- v03: mientras llega la carátula nueva se mantiene la anterior hasta 1,5 s; la app actual se espera 1,5 s antes de cambiar a otra en pausa. Carátulas hasta 720 px.
- Solo funciona con "dividir la isla" activado. En horizontal, con muesca (notch), isla muy estrecha o durante llamadas se comporta como antes.
- Música en pausa sigue en la burbuja mientras la app de audio mantenga la sesión (igual que antes en la principal).
- Si "mostrar cuando está vacía" está apagado, la principal aparece igual mientras haya música.
- Se respeta "visible en la app del reproductor".
- Con música en la burbuja, una notificación nueva reemplaza a la anterior (no hay tercer hueco).

## Hallazgos
- Si la descarga pasa a la burbuja (isla dividida), allí se ve solo el icono, sin aro.
- El aro vale para cualquier aviso con porcentaje (como la original); el indefinido, solo en descargas. La barra de la isla expandida también anima si no hay porcentaje.
- La original usa la animación de Material para cargar; por qué ella la veía quieta NO está confirmado (posible: animaciones desactivadas en el teléfono).
- La original recibida es 0.4.2-beta y la suya dice 0.5.0: confirmar si hay una más nueva antes del pedido 12.
- Ideas del issue no planeadas: menú con accesos, contactos, relojes, volumen y brillo (muy grande); desbloqueo biométrico; notificaciones apiladas; gestos extra; más iconos; degradado en reproductor; modo notch; barra de navegación opaca; bucle con Gemini; ocultar según app en primer plano; opciones de barra de estado; colores de iconos.
- Ya existen: fondo borroso de portada (opción) y barra de progreso arrastrable (v05, sin probar).
- v02 a v08 siguen sin compilar ni probar en su teléfono.

## Verificación
- v13: revisados usos y llaves/paréntesis de `NotificationAlerter.kt`. Sin compilar ni probar. Probar: notificación en modo sonido y en modo vibrar; silencio (no vibra); comparar con la vibración del teléfono.
- Si aún no es igual: hay marcas (ej. Samsung) con patrón elegido en ajustes que la app quizá no puede leer (sin comprobar). Salida: apagar «Vibrar o sonar al notificar» y dejar que avise el sistema (con «Silenciar alertas del sistema» y «No dejar las notificaciones en el panel» apagados). Preguntar marca y modelo.
- v12: revisados usos y llaves/paréntesis. Sin compilar ni probar. Probar: varios mensajes del mismo chat y de chats distintos; descartar desde el panel y desde la isla; con «no dejar en el panel» activado (riesgo de cuenta rara ahí).
- v11: revisados usos y llaves/paréntesis. Sin compilar ni probar. Probar: deslizar con música en la burbuja y en la isla sola; en pausa (debe descartar como antes); tocar sigue abriendo; en horizontal, hacia la cámara sigue pegando.
- v10: 946 textos en `res/values-es/`, `es` en `locales_config.xml`; XML válido y variables `%` iguales al inglés. Sin compilar ni probar. Probar: elegir Español y recorrer pantallas; textos largos en botones; revisar que se entiendan.
- v09: revisados usos y llaves/paréntesis. Sin compilar ni probar. Probar: descarga con porcentaje (avanza y marca ✓); descarga sin tamaño (aro girando); isla dividida y estrecha (la cámara no lo tapa); tocar para expandir (barra); cancelar.
- v08: revisados imports y usos. Sin compilar ni probar. Probar: con Shizuku activo, instalar y mirar el permiso en Ajustes > Apps.
- v07: revisados usos del evento, llaves y XML. Sin compilar ni probar. Probar: abrir la app y permitir "Dispositivos cercanos"; bajar de decena; 30% o menos; desconectar; con una notificación en pantalla.
- v06: revisados el flujo y llaves/paréntesis. Sin compilar ni probar. Probar: varios mensajes seguidos en un grupo; uno a los 5 s; otra app dentro de la pausa. Si Android aún saca su ventana emergente, revisar ese ajuste.
- v05: comprobados usos, imports y llaves/paréntesis. Sin compilar ni probar en teléfono.
- Probar v05: tocar la barra; arrastrar más de 5 s; cambiar de canción mientras arrastra; en pausa; con una app que no permita adelantar; que arrastrar no descarte la isla.
- v04: probar abrir el reproductor y no tocar (cierra normal); tocar "siguiente" varias veces y esperar (5 s).
- v03: causas halladas en código: carátulas por enlace reducidas a 128 px; miniatura del sistema antes que el enlace; si la app se veía "parada" un instante se elegía otra sesión en pausa. Sin compilar ni probar en teléfono.
- Probar v03: pasar varias canciones con el reproductor abierto y otra app en pausa; cerrar la app de música; canción sin carátula.
- Revisados los caminos del código y llaves/paréntesis. Sin compilar ni ejecutar.
- Probar: poner música; recibir notificación; tocar la burbuja y cerrar; pausar; cerrar la app de música; girar el teléfono; bloquear y desbloquear; con temporizador activo.

## Para retomar
v13: `buzz` y `systemPattern` en `NotificationAlerter.kt`. El `gracie-island-main.zip` recibido en este chat NO tiene los cambios de las entregas anteriores (sin `values-es`): seguir acumulando hasta que confirme subida.
v12: `appCounts`/`messageCount` en el listener, `observeAppCounts` en `IslandOverlayController.kt` (usa `trailingText`). Siguiente: preguntarle por vibración e iconos cortados; luego ÚLTIMO PASO (pedido 12), avisando en MAYÚSCULAS.
v11: `MusicSwipe.kt`, `musicPill` en `islandSwipeToDismiss`, arrastre en `SatelliteBubble`. (Hecho en v12) número de notificaciones de la misma app a la derecha de la isla pequeña (`CutoutNotificationListenerService.kt`).
v09: `CollapsedProgressRing.kt` (nuevo, aro y animación), llamada en `CollapsedContent` de `DynamicIsland.kt`, espacio en `collapsedTrailingContentWidthDp` y `hasCollapsedTrailingContent`; indefinido en `handleDownload`. v10: `res/values-es/` (todo texto nuevo debe añadirse también ahí). (Descartado) barritas, muestra enviada; esperar aprobación de la burbuja alargada y color (ancho ~82 frente a 44: revisar `satelliteSplitDp`, zona táctil y cámara). Ojo: en la isla sin dividir puede haber un botón a la derecha (opción «Botón derecho») que ocupa el mismo sitio.
v08: `grantBluetoothWithShizuku` en `Permissions.kt`, llamado desde `ExpressiveCutoutApp.kt`; diálogo de respaldo en `MainActivity.kt`.
v07: `handleHeadphoneBattery` en `SystemEventMonitor.kt`, `headphonesLow` e `isPersistentType` en `IslandOverlayController.kt`, permiso en `MainActivity.kt`.
v06: `isCoolingDown`, `lastShownAt`, `APP_COOLDOWN_MS` en `CutoutNotificationListenerService.kt`.
v05: `SeekableProgressBar`, `LocalScrubbingChange`, `scrubbing` en `DynamicIsland.kt`; `seekTo` y `seekable` en `NowPlaying.kt` y `MediaPlaybackMonitor.kt`.
v03: `MediaPlaybackMonitor.sync()` (`SWITCH_GRACE_MS`, `ART_HOLD_MS`, `THUMBNAIL_PX`), `MAX_ART_PX` y `loadArtImageBitmapOrNull` en `BitmapUtils.kt`.
`musicDocks()`, `syncMusicDock()` y el bloque `CutoutSignal.Music` en `IslandOverlayController.kt`. Si no compila, pedir la línea en rojo.
