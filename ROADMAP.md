# Hoja de Ruta de Funcionalidades — Auxio Fork

> [!NOTE]
> Este documento recoge las funcionalidades adicionales propuestas tras la revisión de **Auxio Fork** (v4.2 / v4.2.1), organizadas por impacto y esfuerzo de implementación para consultarlas en futuras versiones (p. ej. v4.3).
>
> **Funcionalidades descartadas explícitamente** (no volver a proponer salvo petición expresa):
> - Letras sincronizadas (`.lrc`)
> - Crossfade entre pistas

---

## Notas técnicas transversales (post-auditoría v4.2.1)

- **Testing en JVM listo:** [build.gradle](file:///opt/proyectos/auxio/Proyecto/app/build.gradle) ya incluye **Robolectric 4.18.1** y **`androidx.test:core-ktx:1.7.0`** (ver ejemplos en [ListeningHistoryDatabaseTest.kt](file:///opt/proyectos/auxio/Proyecto/app/src/test/java/org/oxycblt/auxio/wrapped/data/ListeningHistoryDatabaseTest.kt) y [FavoritesCodecTest.kt](file:///opt/proyectos/auxio/Proyecto/app/src/test/java/org/oxycblt/auxio/smart/FavoritesCodecTest.kt)). Cualquier nueva query de Room, migración o codec JSON debe cubrirse aquí sin depender de emulador.
- **Botones dinámicos en toolbars:** [AuxioToolbar.kt](file:///opt/proyectos/auxio/Proyecto/app/src/main/java/org/oxycblt/auxio/ui/AuxioToolbar.kt) no observa cambios del `MenuBuilder` tras inflarlo. Cualquier acción nueva con estado/icono/visibilidad dinámica debe actualizarse vía `getMenuButton(...)`, `setMenuItemEnabled(...)` o `setMenuItemVisible(...)`.

---

## 1. Alto impacto y poco esfuerzo (ideales para v4.2.x / v4.3)

- **Respaldo de favoritos junto al historial**: Actualmente [FavoritesRepository.kt](file:///opt/proyectos/auxio/Proyecto/app/src/main/java/org/oxycblt/auxio/smart/FavoritesRepository.kt) guarda los favoritos en `SharedPreferences` aparte y no se incluyen en la exportación/importación de [HistoryPortability.kt](file:///opt/proyectos/auxio/Proyecto/app/src/main/java/org/oxycblt/auxio/wrapped/data/HistoryPortability.kt). Incluirlos en el JSON de copia de seguridad (o permitir exportarlos como `.m3u`) evita perderlos al cambiar de dispositivo.
  - *Nota técnica:* `FavoritesRepositoryImpl` carga y decodifica el JSON en su constructor (hilo principal); al modificarlo, conviene mover la carga inicial a `Dispatchers.IO`.
- **Botón de "Favorito" en el minirreproductor**: [ActionMode.kt](file:///opt/proyectos/auxio/Proyecto/app/src/main/java/org/oxycblt/auxio/playback/ActionMode.kt) solo ofrece `NEXT`, `REPEAT` o `SHUFFLE` en la barra inferior. Añadir `FAVORITE` con la misma animación del corazón facilita marcar canciones sin abrir el panel completo.
- **Más listas inteligentes** en [SmartPlaylistModels.kt](file:///opt/proyectos/auxio/Proyecto/app/src/main/java/org/oxycblt/auxio/smart/SmartPlaylistModels.kt):
  - *Escuchadas recientemente* (reutilizando `lastPlayedAtMs`, ya limpio de saltos).
  - *Olvidadas* (canciones con muchas reproducciones que llevan >30 o >60 días sin sonar).
  - *Más saltadas* (aprovecha el registro de saltos para revisar o limpiar la biblioteca).
  - *Nota técnica:* Como `observeAllSongStats()` y `observeSongStats()` en [ListeningHistoryDatabase.kt](file:///opt/proyectos/auxio/Proyecto/app/src/main/java/org/oxycblt/auxio/wrapped/data/ListeningHistoryDatabase.kt) filtran `WHERE listenedMs > 0`, **no devuelven canciones con solo saltos**. Para *Más saltadas* hará falta una query específica (p. ej. agregando `SUM(CASE WHEN skipped THEN 1 ELSE 0 END)` sin contaminar `lastPlayedAtMs`).
- **Mostrar contador de saltos en el detalle de canción**: Añadir las veces que se ha saltado una canción junto a sus reproducciones en [SongDetailDialog.kt](file:///opt/proyectos/auxio/Proyecto/app/src/main/java/org/oxycblt/auxio/detail/SongDetailDialog.kt).
  - *Nota técnica:* Requiere también consultar los saltos aparte de `observeSongStats(songUid)` por el mismo filtro `listenedMs > 0`.
- **Indicador de historial pausado y acceso rápido**: `trackingPaused` ya existe en [WrappedSettings.kt](file:///opt/proyectos/auxio/Proyecto/app/src/main/java/org/oxycblt/auxio/wrapped/data/WrappedSettings.kt), pero queda oculto dentro del diálogo de gestión. Un aviso discreto cuando está en pausa evita olvidar reactivarlo.
  - *Nota técnica:* Conviene observar `WrappedSettings.Listener` y cachear `trackingPaused` / exclusiones en memoria para evitar lecturas síncronas de `SharedPreferences` bajo lock.
- **Enlace a Wrapped / copias de seguridad desde Ajustes**: Añadir un acceso en [preferences_root.xml](file:///opt/proyectos/auxio/Proyecto/app/src/main/res/xml/preferences_root.xml) para encontrar exportar/importar y exclusiones sin tener que entrar en la pestaña de Wrapped.

---

## 2. Comodidad y experiencia diaria (esfuerzo medio)

- **Historial de búsquedas recientes**: Guardar las últimas consultas en [SearchFragment.kt](file:///opt/proyectos/auxio/Proyecto/app/src/main/java/org/oxycblt/auxio/search/SearchFragment.kt) con borrado individual o completo, además de un filtro rápido de *Solo favoritos*.
  - *Nota técnica:* `MainActivity` usa `windowSoftInputMode="adjustNothing"` y `SearchFragment` no oculta el teclado al pulsar atrás del sistema; al tocar esta pantalla conviene aplicar insets `WindowInsetsCompat.Type.ime()` al `RecyclerView` y ocultar el teclado en *back*.
- **Deslizar la carátula para cambiar de canción**: Gesto horizontal (izquierda/derecha) sobre la portada en el reproductor para pasar a la pista siguiente/anterior, activable desde Ajustes.
  - *Nota técnica:* [PlaybackPanelFragment.kt](file:///opt/proyectos/auxio/Proyecto/app/src/main/java/org/oxycblt/auxio/playback/PlaybackPanelFragment.kt) ya emplea un `ViewPager2` para la portada; revisar primero cómo gestiona el deslizamiento actual antes de añadir un detector de gestos propio.
- **Deslizar en listas para añadir a la cola (*swipe-to-queue*)**: Gesto lateral sobre filas de canciones para ejecutar "Reproducir a continuación" o "Añadir a la cola" sin abrir el menú contextual.
- **Indicador visual de favorito en las filas de canciones**: Pequeño icono discreto en las listas para identificar de un vistazo qué temas están marcados como favoritos.
- **Ecualizador integrado de respaldo**: Hoy `action_open_equalizer` abre el ecualizador del sistema y muestra error si no hay ninguno instalado. Se puede incluir uno ligero de 5 bandas + *BassBoost* con presets usando las APIs nativas de Android (`Equalizer` / `BassBoost`).

---

## 3. Más ambiciosa

- **Editor básico de etiquetas (título, artista, álbum, género)**: Dado que `musikr` ya integra TagLib (`musikr/src/main/cpp/taglib`), permitir corregir metadatos sucios sin salir de la app resulta muy útil para descargas (p. ej. con Seal). Requiere gestionar permisos de escritura SAF/MediaStore y reindexar la pista modificada.
  - *Nota técnica:* La capa JNI (`JInputStream`, `JStringRef`, `JClassRef`, `taglib_jni.cpp`) ya está endurecida (`checkJniException`, `NewString` UTF-16, `-fvisibility=hidden`), pero [JInputStream.cpp](file:///opt/proyectos/auxio/Proyecto/musikr/src/main/cpp/JInputStream.cpp) es **solo lectura** (`writeBlock`/`insert`/`removeBlock` lanzan `Not implemented`), por lo que habrá que implementar escritura sobre SAF/FileDescriptor. Además, el formateador C++ de Spotless (Eclipse CDT) falla con `#if` o literales `u""` dentro de funciones; validar cualquier cambio C++ con `./gradlew spotlessCheck :musikr:externalNativeBuildDebug`.
