---
name: auxio-qa-audit
description: Auditoría integral pre-release de Auxio Fork. Inspecciona los archivos modificados en Git, ejecuta tests unitarios de `:app` (y `:musikr` si cambió) y coordina las skills de revisión de código, ANR, seguridad JNI, R8 e Intents/permisos según el tipo de cambio.
---

# Auxio Fork — Auditoría QA Pre-Release

Usa esta skill al cerrar una fase o antes de publicar una nueva release de **Auxio Fork** (`/opt/proyectos/auxio/Proyecto`). Ejecuta únicamente las auditorías relevantes según los archivos tocados en el `git diff` para mantener el análisis preciso y eficiente.

> **Solo lectura por defecto:** No modifiques código ni hagas `git commit`/`git push` salvo que el usuario lo pida explícitamente tras revisar el informe.

## Flujo paso a paso

### 1. Inspeccionar el alcance de los cambios
```bash
git -C /opt/proyectos/auxio/Proyecto status -sb
git -C /opt/proyectos/auxio/Proyecto diff --stat
```
Clasifica los archivos modificados y nuevos (excluye siempre `musikr/src/main/cpp/taglib/**`, que es la dependencia vendored).

### 2. Tests unitarios (siempre)
- Ejecuta `:app:testDebugUnitTest`.
- Si algún archivo bajo `musikr/` cambió, incluye también `:musikr:testDebugUnitTest`.
```bash
cd /opt/proyectos/auxio/Proyecto && ANDROID_HOME=/home/usuario/Android/Sdk ANDROID_SDK_ROOT=/home/usuario/Android/Sdk ./gradlew -Dkotlin.daemon.jvmargs=-Xmx3g :app:testDebugUnitTest :musikr:testDebugUnitTest --console=plain
```
(Omite `:musikr:testDebugUnitTest` si `musikr/` no tiene cambios.)

### 3. Auditorías obligatorias sobre el diff (siempre)
1. **Revisión de bugs y regresiones (`open-code-review-delegate`):**
   - Lee `/home/usuario/.agents/skills/open-code-review-delegate/SKILL.md` y ejecútala en modo workspace:
     ```bash
     cd /opt/proyectos/auxio/Proyecto && ocr delegate preview --format json --exclude "musikr/src/main/cpp/taglib/**"
     ```
   - Resuelve reglas con `ocr delegate rule --format json <rutas...>` y revisa todos los archivos reportados (`coverage_rate` 100%).
2. **Auditoría estática de ANR (`anr-audit-and-fix`, Path A):**
   - Lee `/home/usuario/.gemini/antigravity-cli/skills/anr-audit-and-fix/SKILL.md` y `references/risk_analysis_guide.md`.
   - Revisa operaciones bloqueantes, I/O, decodificación de bitmaps o mutaciones de Views fuera del hilo principal en los archivos modificados/nuevos. Demuestra el hilo ejecutor antes de reportar cada hallazgo.

### 4. Auditorías condicionales (según archivos cambiados)
- **Si cambió `musikr/src/main/cpp/`, `TagLibJNI.kt` o `TagLibWriter.kt`:**
  - Lee y aplica `android-jni-security` (`/home/usuario/.gemini/antigravity-cli/skills/android-jni-security/SKILL.md`): validación de límites, `GetByteArrayRegion` frente a pinning, `ExceptionCheck()`, `catch (...)`, manejo de FDs/TOCTOU y reglas R8 `@Keep`.
- **Si cambió `app/build.gradle`, `build.gradle` o `proguard-rules.pro`:**
  - Lee y aplica `r8-analyzer` (`/home/usuario/.gemini/antigravity-cli/skills/r8-analyzer/SKILL.md`).
- **Si cambió `AndroidManifest.xml`, componentes exportados, permisos o manejo de `Intent`s:**
  - Lee y aplica `android-intent-security` (`/home/usuario/.gemini/antigravity-cli/skills/android-intent-security/SKILL.md`) y/o `android-permissions-security` (`/home/usuario/.gemini/antigravity-cli/skills/android-permissions-security/SKILL.md`).

### 5. Informe final consolidado
Presenta un único informe conciso en español con:
1. **Resumen de tests unitarios** (PASS/FAIL y módulos ejecutados).
2. **Cobertura de revisión** (`total_files`, `reviewed_files`, `skipped_files`, `coverage_rate`).
3. **Hallazgos agrupados por severidad:**
   - **Critical / High:** bugs graves, ANR confirmados, riesgos de seguridad o pérdida de datos.
   - **Medium:** defectos funcionales secundarios, fugas/rendimiento o hardening JNI/R8.
   - **Low:** código muerto, i18n pendiente o mejoras menores.
4. **Candidatos ANR descartados** (una línea por candidato con el motivo).
5. **Propuesta de siguiente paso** (preguntar si corregir hallazgos antes de compilar con `auxio-release-syncthing`).
