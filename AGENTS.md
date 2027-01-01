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
- Firma: clave PÚBLICA a propósito (decisión del usuario): `keystore/roottem-public.jks`, contraseña `roottem-public`, alias `roottem-public`. Está en el repo y en `app/build.gradle.kts`; no cambiarla nunca, para que las actualizaciones se instalen encima. No hacen falta secretos de GitHub.
- Cada entrega: verificar que compila, dar el enlace del APK (Releases) y no afirmar que funciona sin comprobarlo.
- Archivos de máximo 24 MB.

## Estructura
- `app/src/main/java/com/claude/roottem/Core.kt`: preferencias, validación de MAC, ejecución con `su`, generador de script.
- `app/src/main/java/com/claude/roottem/MainActivity.kt`: interfaz (vistas por código, sin XML).
- `app/src/main/assets/`: `hotspot-filter.sh` (servicio permanente que se instala en /data/adb/service.d; lee la configuración de /data/adb/roottem) y scripts auxiliares (`apply.sh`, `remove.sh`, `status.sh`, `state.sh`, `reset.sh`, `show.sh`, `vpnif.sh`, `vpncheck.sh`, `kick.sh`, `maxclients.sh`, `names.sh`, `traffic.sh`). `Daemon.kt` es un proxy DNS que corre como root con `app_process` (puerto 5354) y cuenta bytes por dominio en la cadena HSDOM; `Widgets.kt` tiene el medidor (SpeedGraph) y los iconos (DevIcon).
- Cadenas iptables: HSFILTER (lista blanca), HSRATE (velocidad, con velocidad inteligente integrada vía `liverate`/`smartover.conf`/`smartlive.conf`), HSACC (contadores de uso), HSBLK (cortados por cuota), HSDNS (dominios, string match), HSVPN (kill switch), HSDOM (tráfico por dominio), HSSLOW (dominios lentos), HSVPNA (aceptar reenvío por VPN), HSMOB (límite de bajada de datos móviles propios), HSLOCK ("uso de datos": bloqueo de datos móviles con prioridad total); nat: HSDNSNAT.

## Historial
- 0.0.1: primera versión. Lista blanca (añadir, eliminar, desde conectados), límite KB/s por aparato, estado, aplicar, ver reglas, quitar todo, arranque automático.
- 0.0.2: pestañas (Inicio, Dispositivos, Dominios, VPN, Ajustes); límite de velocidad global configurable y por aparato; uso de datos por aparato y cuota con corte de internet; lista de conectados con "Autorizar"; bloqueo de dominios (listas, pegar, presets) y opción AdGuard Home; sección VPN con enrutado del hotspot y kill switch; el servicio ahora lee su configuración de archivos.
- 0.0.3: arreglo del hotspot por VPN (cadena HSVPNA que acepta el reenvío por la VPN, ruta de vuelta tabla 201, ajuste MSS); interruptor de internet por aparato; horario global y por aparato; dominios bloqueados por aparato; dominios permitidos sin acceso (global); plan por aparato con vigencia, añadir datos y corte automático al vencer.
- 0.0.4: lista de exclusión de la VPN por dominio o IP (global y por aparato); modo "solo registrados" que expulsa al resto; expulsar a mano con bloqueo temporal; nombres de aparatos detectados (nombre DHCP del Mobile Hotspot); máximo de dispositivos del hotspot hasta 50.
- 0.0.5: registro de tráfico por dominio y por aparato con historial (pestaña Tráfico, proxy DNS Daemon.kt); círculo verde/rojo de internet en la cabecera; medidor de velocidad (hotspot, Internet del A12 o VPN); IP pública del A12 y de salida del hotspot con ubicación; iconos por aparato (móvil, tablet, TV, PC, otro); dominios con velocidad reducida (HSSLOW); modo por aparato "Sin VPN" (sale directo por Starlink); pantalla "Red del hotspot" (solo lectura: el DHCP del sistema no se puede configurar con root en el A12).
- 0.0.6: historial de aparatos conectados (sin fechas, con botón "Dar permiso"); lista extensa de anuncios y rastreadores (`assets/ads-domains.txt`, ~500 dominios); lista de dominios bloqueados plegable y en orden alfabético; tarjetas individuales para cada aparato de la lista blanca, ordenadas por consumo; "Conectados ahora" arriba en Dispositivos y resumido en Inicio; consumo de internet del A12 (Wi-Fi y datos móviles, 1 semana o 1 mes) y velocidad promedio y máxima de la semana (el servicio guarda `netday.db`); las reglas DNS ahora se cargan con iptables-restore en la cadena HSDNSQ.
- 0.0.7: pestaña Perfiles (grupos de dominios por red social o juego: activar/apagar el tráfico, velocidad de todo el perfil o de cada dominio, añadir/pegar/quitar dominios o IP/CIDR); perfil Roblox por defecto con 1 MB/s (1000 KB/s) por dominio sacado de una captura de PCAPdroid, más presets de redes sociales; `slow.conf` ahora lleva "dominio velocidad grupo" (velocidad 0 = cortar) y `build_slow` comparte el cubo hashlimit por grupo.
- 0.0.8: Modo host / Modo admin (`Remote.kt`). Host (A12 con root): servicio en primer plano + wakelock + arranque al encender, servidor en el puerto 8787, canal AES-GCM con clave derivada de un código de emparejamiento de 16 caracteres, anti-repetición (nonce + hora), bloqueo tras fallos, solo clientes de red privada. Admin (otro teléfono, sin root): `RemotePrefs` y `Root.run/runAsset/RootShell.exec/ConfGen.applyAll` se reenvían al host. Una sola sesión a la vez; no se cierra hasta que el admin pulse "Cerrar sesión de administración" o el host "Terminar sesión". Etiqueta "Modo admin"/"Modo host" junto a "Root-tem".
- 0.0.9: Actualización de la app (`Update.kt`, objeto `Upd`): entre admin y host por el canal cifrado (órdenes `ver`, `getapk`, `putapk`, `installapk`; el host instala con `pm install -r` como root y el `BootReceiver` reactiva el servicio con MY_PACKAGE_REPLACED; el admin instala con PackageInstaller), y desde GitHub (releases/latest). Registro de errores en español: `diag_loop` del script (`errors.log` con `epoch|R/N/V|texto`, `diag.now`), mostrado en Inicio; detecta Wi-Fi caído, router inalcanzable, sin salida, VPN, DNS, reenvío/NAT, MAC no registradas y aparatos cortados por la app.
- 0.0.10: velocidad de los "Dominios permitidos sin acceso" (global `ALLOW_RATE` en settings.conf + por dominio en `allowrate.conf`; hashlimit `alu<R>`/`ald<R>` en HSFILTER y HSBLK, por aparato) y bloqueo de la app (`Lock.kt`, `AppLock`: contraseña con PBKDF2 en prefs locales `roottem_lock`, huella con la API de framework `BiometricPrompt` en Android 10+, rebloqueo tras 30 s en segundo plano, espera tras 5 fallos). El bloqueo es local de cada teléfono y no viaja por el modo admin.
- 0.0.11: QR de emparejamiento del host (`QrCode.java`, codificador propio verificado con OpenCV, QR `roottem://pair?c=CODIGO&i=IPs`; se lee con la cámara del otro teléfono y el filtro de intents de `MainActivity` conecta como admin tras confirmar), perfil "Neo Monsters" y opción por perfil "Dar acceso a quienes no tienen internet" (`Prof.open`: sus dominios se añaden a allow.conf), y portal cautivo (`Portal.java` con app_process: DNS que responde la IP del hotspot + HTTP que redirige al aviso; el script lo activa tras 60 s sin internet con las cadenas nat HSPORTAL y filter HSPORTF; prueba de 60 s con `portal.test`).
- 0.0.12: arreglo del contador de uso negativo (el shell del teléfono hace aritmética de 32 bits y desbordaba a los 2 GB; ahora se usa `expr` de 64 bits en `add_usage`, cuota y `net_sample`, con `fix64` en el script y `fix32` en la app para curar valores negativos). Velocidad por dominio: coincidencia anclada en `build_slow` y marcado de conexiones por SNI/Host con `iptables -t mangle` (cadena `HSSNI`, `sni.groups`, CONNMARK) y respaldo por IP; interruptores `BLOCK_QUIC` y `SNI_BLOCK` (`sniblock.conf`, solo si la lista manual tiene 80 dominios o menos). No hay VpnService: el tráfico del hotspot no pasa por él y chocaría con Proton VPN.
- 0.0.13: arreglo de la lista blanca duplicada. `Store.devices()` ahora normaliza
  la MAC de cada línea guardada (minúsculas, guiones a dos puntos) antes de
  usarla como clave; si dos líneas antiguas representaban el mismo aparato con
  otro formato, se combinan en una sola (conservando el nombre si una de las
  dos lo tenía) y se reescribe el archivo limpio la primera vez que se lee.
- 0.0.14:
  - Base de "Conexión persistente" (sin pantalla propia todavía, pendiente para la próxima
    versión): `WNet` (redes Wi-Fi guardadas, hasta 50, con prioridad 1/2/3 y una "decisiva"),
    `net_manager()` en el script (reconecta Wi-Fi con `cmd wifi connect-network`, respaldo por
    datos móviles con tipo de red configurable, ciclo de encendido/apagado de la señal móvil
    manual o automático para problemas de conexión en Cuba, límite de bajada de datos móviles
    propios con `HSMOB`, y bloqueo "uso de datos" con prioridad total sobre todo lo demás con
    `HSLOCK`). Todo esto solo tiene efecto si en el futuro se añade la pantalla que lo activa.
  - Velocidad inteligente (pestaña Ajustes): reparte una bolsa total de KB/s entre los aparatos
    conectados (menos aparatos, más velocidad cada uno); a un aparato inactivo le reserva una
    velocidad más alta hasta que empieza a consumir de forma sostenida. Un cambio manual de la
    velocidad de un aparato mientras está activa manda sobre el cálculo automático para ese
    aparato, y se pierde (vuelve a la velocidad de antes de activarla) al apagar la opción.
    Cálculo cada 8 s en el script (`smart_speed()`, `smartover.conf`, `smartlive.conf`).
  - Administración persistente: el teléfono administrador se reconecta solo con el código que
    ya tiene guardado, sin volver a escanear el QR, también si el host cambió de IP (prueba la
    última IP conocida y, si no responde, escanea su propia subred en el puerto 8787) o si el
    host pulsó "Terminar sesión". La única forma de quitarle el acceso de verdad es que el host
    genere un "Nuevo código" (`Remote.autoReconnect`, aviso en ambas pantallas de Ajustes).
  - Arreglo (en principio) de la lista blanca y las tarjetas de Ajustes repitiéndose en el
    teléfono administrador: `startUi()` ya no puede ejecutarse dos veces sobre la misma
    pantalla (p. ej. por una huella digital que confirma dos veces), y la huella ya no puede
    disparar dos confirmaciones a la vez. No se ha podido reproducir el fallo original para
    confirmar del todo la causa; si sigue pasando, decir en qué momento ocurre (al cambiar de
    pestaña, al reconectar el admin, al desbloquear con huella...).
- 0.0.15: pantalla "Conexión" (antes el motor de 0.0.14 no tenía dónde activarse): Wi-Fi
  guardadas (añadir/editar/eliminar, prioridad 1-3 y una decisiva), respaldo por datos
  móviles con tipo de red, ciclo de la señal móvil (apagado/manual con botón de efecto
  inmediato/automático) y segundos, velocidad de bajada de los datos móviles propios, y
  "uso de datos" (bloqueo con prioridad total salvo la lista de dominios permitidos, con
  velocidad compartida configurable).

