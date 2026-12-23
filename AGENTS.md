# Root-tem — guía para agentes

App Android (Kotlin, sin dependencias externas) que organiza los comandos root del hotspot del Galaxy A12:
lista blanca de MAC (iptables, cadena HSFILTER), límite de velocidad por aparato (HSRATE, hashlimit) y
script permanente en `/data/adb/service.d/hotspot-filter.sh`.

## Reglas
- Paquete fijo: `com.claude.roottem`.
- Versiones: empiezan en 0.0.1 y suben de uno en uno (0.0.2, 0.0.3...) en cada actualización.
  Única fuente: `version.properties` (`versionName` y `versionCode`, este último +1 cada vez).
  Al subir versión, actualizar también el historial de abajo.
- Velocidades siempre en MB/s y KB/s.
- Interfaz y textos en español; diseño ligero y simple.
- Compilación solo con GitHub Actions (`.github/workflows/build.yml`); el usuario solo tiene el teléfono.
- Firma: la misma clave siempre, en secretos de GitHub (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`).
  Nunca pedir contraseñas ni tokens en el chat. Nunca subir el keystore al repo.
- Cada entrega: verificar que compila, dar el enlace del APK (Releases) y no afirmar que funciona sin comprobarlo.
- Archivos de máximo 24 MB.

## Estructura
- `app/src/main/java/com/claude/roottem/Core.kt`: preferencias, validación de MAC, ejecución con `su`, generador de script.
- `app/src/main/java/com/claude/roottem/MainActivity.kt`: interfaz (vistas por código, sin XML).
- `app/src/main/assets/`: scripts de shell (`status.sh`, `apply.sh`, `remove.sh`, `show.sh`, `neigh.sh`) y plantilla `hotspot-filter.tpl`.

## Historial
- 0.0.1: primera versión. Lista blanca (añadir, eliminar, desde conectados), límite KB/s por aparato, estado, aplicar, ver reglas, quitar todo, arranque automático.
