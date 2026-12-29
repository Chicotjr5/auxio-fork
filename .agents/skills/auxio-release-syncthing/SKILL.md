---
name: auxio-release-syncthing
description: Compila la APK de release firmada de Auxio Fork, elimina las versiones previas de release del fork en Syncthing (`/data/sincronizar/fitotrack-apk`) y copia la nueva APK para probarla en el móvil antes de subir cambios a GitHub.
---

# Auxio Fork — Build Release & Deploy to Syncthing

Usa esta skill cuando quieras compilar y sincronizar una nueva APK de release de **Auxio Fork** en Syncthing para probarla y validarla en el móvil antes de hacer `git push` a GitHub.

## Rutas fijas del proyecto
- **Repositorio:** `/opt/proyectos/auxio/Proyecto`
- **Gradle:** `/opt/proyectos/auxio/Proyecto/gradlew`
- **Keystore de firma:** autodetectado por `app/build.gradle` (`keystore.properties`, `../keystore/keystore.properties`, o `../../fito-track/keystore/keystore.properties`)
- **APK generada:** `/opt/proyectos/auxio/Proyecto/app/build/outputs/apk/release/app-release.apk`
- **Carpeta Syncthing:** `/data/sincronizar/fitotrack-apk`

## Flujo paso a paso

1. **Comprobar estado de Git**
   ```bash
   git -C /opt/proyectos/auxio/Proyecto status -sb
   ```
   Revisa los cambios locales y la rama activa (por ejemplo `v4.3-fork`). **No hagas `git push` todavía.**

2. **Obtener `versionName` actual desde `app/build.gradle`**
   ```bash
   VERSION_NAME=$(grep -E '^\s*versionName\s+"' /opt/proyectos/auxio/Proyecto/app/build.gradle | head -n1 | sed -E 's/.*"([^"]+)".*/\1/')
   echo "Version: $VERSION_NAME"
   ```

3. **Ejecutar tests unitarios (antes de compilar release)**
   ```bash
   cd /opt/proyectos/auxio/Proyecto && ANDROID_HOME=/home/usuario/Android/Sdk ANDROID_SDK_ROOT=/home/usuario/Android/Sdk ./gradlew -Dkotlin.daemon.jvmargs=-Xmx3g :app:testDebugUnitTest
   ```
   Asegúrate de que todos los tests pasen (código `0`) antes de lanzar la compilación de release. Ejecuta ambos comandos de forma secuencial para evitar OOM del daemon de Kotlin.

4. **Compilar la APK de release firmada**
   ```bash
   cd /opt/proyectos/auxio/Proyecto && ANDROID_HOME=/home/usuario/Android/Sdk ANDROID_SDK_ROOT=/home/usuario/Android/Sdk ./gradlew -Dkotlin.daemon.jvmargs=-Xmx3g :app:assembleRelease
   ```
   Verifica que el comando termine con código `0` y que exista `/opt/proyectos/auxio/Proyecto/app/build/outputs/apk/release/app-release.apk`.

5. **Eliminar versiones previas de release de Auxio Fork en Syncthing**
   ```bash
   rm -f /data/sincronizar/fitotrack-apk/Auxio-Fork-*.apk
   ```
   > **Importante:** Elimina **únicamente** `Auxio-Fork-*.apk`. No borres otros archivos de la carpeta como `Fit-Track_Fork-*`, `FitoTrack-debug.apk`, `Auxio-*-debug.apk`, `.stfolder` ni `.stignore`.

6. **Copiar la nueva APK al directorio de Syncthing**
   ```bash
   cp /opt/proyectos/auxio/Proyecto/app/build/outputs/apk/release/app-release.apk \
      "/data/sincronizar/fitotrack-apk/Auxio-Fork-${VERSION_NAME}-release.apk"
   ```

7. **Verificar el resultado**
   ```bash
   ls -lh /data/sincronizar/fitotrack-apk
   ```
   Confirma que la nueva `Auxio-Fork-<versionName>-release.apk` está presente y que las versiones anteriores de release de Auxio Fork han desaparecido.

8. **Validación en móvil antes de subir a GitHub**
   - Espera a que el usuario pruebe y valide explícitamente la APK en su móvil.
   - **Solo tras confirmación explícita del usuario**, haz commit (si no lo estaba) y ejecuta `git push github <rama>` (por ejemplo, `git -C /opt/proyectos/auxio/Proyecto push github v4.3-fork`).
