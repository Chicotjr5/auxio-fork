# Auxio Fork

**Auxio Fork** (`io.github.chicotjr5.auxio.fork`) es un reproductor de música local para Android 100 % libre, de código abierto y respetuoso con tu privacidad. Funciona completamente sin conexión, sin anuncios y sin rastreadores.

> **Atribución al proyecto original (GPLv3):** Auxio Fork es un fork comunitario independiente de [**Auxio**](https://github.com/OxygenCobalt/Auxio), creado y mantenido originalmente por **Alexander Capehart (OxygenCobalt)**. Este proyecto no está afiliado ni respaldado por el autor original.

## Novedades en Auxio Fork (v4.2)

Además de todas las funciones principales de Auxio, Auxio Fork incorpora:

- **Sección Wrapped (después de Listas de reproducción):** estadísticas de escucha estilo Spotify filtrables por **Esta semana** (empezando el lunes), **Este mes**, **Este año**, **Todo el tiempo** o **rango personalizado**, con modo **Stories**, comparación frente al periodo anterior, tarjetas PNG exportables (4:5 y 9:16), historial reciente editable, creación de playlist con tus canciones más escuchadas y gestión de privacidad/exclusiones (pausa, géneros y carpetas).
- **Exportación e importación de historial:** copia de seguridad en JSON y CSV propio, e importación con deduplicación desde **Spotify** (historial extendido y clásico en JSON), **Last.fm** (CSV) y **ListenBrainz** (JSON/JSONL).
- **Favoritos y listas inteligentes:** botón de corazón en el reproductor y en el menú de cada canción, junto con listas automáticas en *Listas de reproducción* (**Favoritos**, **Más escuchadas**, **Añadidas recientemente** y **Nunca escuchadas**).
- **Navegación por carpetas:** pestaña dedicada para explorar la biblioteca según la estructura real de carpetas y almacenamientos del dispositivo, con reproducción recursiva y guardado rápido como playlist.
- **Utilidades de reproducción:** temporizador de apagado con *fade-out* gradual, selector de velocidad y tono, opción de omitir silencios en ajustes de audio, guardar la cola actual como lista de reproducción y contador/última fecha de escucha en los detalles de canción, álbum y artista.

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
