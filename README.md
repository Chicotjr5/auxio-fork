# Auxio Fork

**Auxio Fork** (`io.github.chicotjr5.auxio.fork`) es un reproductor de música local para Android 100 % libre, de código abierto y respetuoso con tu privacidad. Funciona completamente sin conexión, sin anuncios y sin rastreadores.

> **Atribución al proyecto original (GPLv3):** Auxio Fork es un fork comunitario independiente de [**Auxio**](https://github.com/OxygenCobalt/Auxio), creado y mantenido originalmente por **Alexander Capehart (OxygenCobalt)**. Este proyecto no está afiliado ni respaldado por el autor original.

## Novedades en Auxio Fork

Además de todas las funciones principales de Auxio, Auxio Fork incorpora:

- **Divisor de vídeo y audio en canciones:** separa vídeos o audios largos en pistas individuales sin pérdida para **`.opus`** (Android 10+) y **`.m4a`** (AAC), con respaldo a AAC-LC 256 kbps. Incluye detección automática de cortes (capítulos Vorbis en Ogg Opus, tracklists incrustadas en `DESCRIPTION`/`COMMENT`, capítulos MP4 `chpl` y detección de silencios RMS), pestañas por canción para editar tiempos, título, nombre de archivo, artista/álbum y portada (galería o fotograma del vídeo) con preescucha y escritura nativa de metadatos/portadas con TagLib. Accesible desde el menú principal y desde el menú de tres puntos de cualquier canción.
- **Vista en cuadrícula por pestaña:** selector de vista con 4 opciones (**Original**, **Cuadrícula de 2, 3 o 4 columnas**) independiente para Canciones, Álbumes, Artistas, Géneros y Listas de reproducción.
- **Efectos de audio unificados:** panel único desde «En reproducción» con 3 secciones (**Velocidad**, **Tono** y **Ecualizador** integrado con bandas, presets y refuerzo de graves, además de acceso al ecualizador del sistema).
- **Listas de reproducción rediseñadas:** carrusel horizontal **«Sin escuchar hace tiempo»** en la parte superior para redescubrir listas y canciones olvidadas, listas del usuario con soporte de cuadrícula y **Listas inteligentes** reubicadas debajo en un desplegable colapsable.
- **UI más limpia y negro OLED real:** fondo negro puro (`#000000`) al expandir la pantalla «En reproducción» con el tema negro activado, pantalla de **Ajustes** simplificada con iconos y textos más concisos, y sección **Autor Fork** en *Acerca de* respetando los créditos del creador original.
- **Sección Wrapped (después de Listas de reproducción):** estadísticas de escucha estilo Spotify filtrables por **Esta semana** (empezando el lunes), **Este mes**, **Este año**, **Todo el tiempo** o **rango personalizado**, con modo **Stories**, comparación frente al periodo anterior, tarjetas PNG exportables (4:5 y 9:16), historial reciente editable, creación de playlist con tus canciones más escuchadas y gestión de privacidad/exclusiones (pausa, géneros y carpetas).
- **Exportación e importación de historial:** copia de seguridad en JSON y CSV propio, e importación con deduplicación desde **Spotify** (historial extendido y clásico en JSON), **Last.fm** (CSV) y **ListenBrainz** (JSON/JSONL).
- **Favoritos y listas inteligentes:** botón de corazón en el reproductor y en el menú de cada canción, junto con listas automáticas en *Listas de reproducción* (**Favoritos**, **Más escuchadas**, **Añadidas recientemente** y **Nunca escuchadas**).
- **Navegación por carpetas:** pestaña dedicada para explorar la biblioteca según la estructura real de carpetas y almacenamientos del dispositivo, con reproducción recursiva y guardado rápido como playlist.
- **Utilidades de reproducción:** temporizador de apagado con *fade-out* gradual, opción de omitir silencios en ajustes de audio, guardar la cola actual como lista de reproducción y contador/última fecha de escucha en los detalles de canción, álbum y artista.

## Capturas de pantalla

> Puedes añadir aquí tus capturas en la carpeta `images/` antes de publicar el repositorio en GitHub.

## Compilación y firma

Requiere **JDK 21** y Android SDK:

```bash
./gradlew :app:assembleRelease
```

Para firmar la versión `release`, proporciona la configuración mediante un archivo `keystore.properties` (en la raíz o en `../keystore/keystore.properties`) o mediante las variables de entorno `KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` y `KEY_PASSWORD`.

## Licencia

Distribuido bajo la licencia **GNU General Public License v3.0 (GPLv3)**. Consulta [LICENSE](LICENSE) y [NOTICE](NOTICE) para más detalles.
