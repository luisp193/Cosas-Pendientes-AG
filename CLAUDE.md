# Cosas Pendientes — guía para Claude

App Android (**Java** + vistas XML, una sola Activity) para apuntar tareas pendientes con plazo, fotos y notas a mano con **S Pen**, avisos con sonido y alta automática en el Calendario de Android. Usuario: Luis, con un Samsung con S Pen. El `README.md` es la ficha pública (descargas y novedades): mantenlo al día.

## Reglas fijas
- **Versión:** en `app/build.gradle`, `versionCode` = nº de versión `V<n>` y `versionName` = `1.<n-1>.0` (V11 → `1.10.0`). Súbelo +1 en cada versión que se compile y publique.
- **Nombre del APK:** lo pone Gradle solo, `CosasPendientes_V<versionCode>.apk` (bloque `applicationVariants` de `app/build.gradle`). No lo cambies.
- **Publicar:** copia el APK a `releases/CosasPendientes_V<n>.apk` (se guardan todas las versiones) y en el `README.md`:
  - añade una fila arriba de la tabla «Descargar APK» con `**V<n>** (\`1.x.0\`) — Actual`, el enlace `raw/main/releases/...` y las novedades;
  - quita «— Actual» de la fila anterior;
  - actualiza el nombre del APK en el paso 1 de «Cómo instalarla en Android».
- **Commits:** prefijo convencional (`feat:`, `fix:`, `docs:`, `chore:`) y `(V<n>)` al final cuando hay versión nueva, p. ej. `feat: ... (V12)`.
- **No borrar datos del usuario:** la app se actualiza instalando encima sin desinstalar. Cualquier cambio en `TaskItem` debe seguir leyendo el JSON antiguo (campos nuevos con `opt...` y valor por defecto).
- Textos de la app y comentarios **en español**.

## Compilar
- `gradle assembleDebug` (JDK 17+, Android SDK API 35). Salida: `app/build/outputs/apk/debug/CosasPendientes_V<n>.apk`.
- No hay Gradle wrapper (`gradlew`) ni workflow de GitHub Actions en el repo.
- **En este PC no hay Java ni Android SDK** (`java` no existe): no se puede compilar aquí tal cual. Antes de prometer un APK, decide con Luis cómo compilar (instalar JDK + SDK, o añadir un workflow de GitHub Actions como en el repo de IPs).
- **Firma:** no hay keystore en el repo (`*.jks`/`*.keystore` en `.gitignore`); los APK van firmados con la clave debug de la máquina que compila. Si se compila en otra máquina con otra clave, Android **no dejará instalar encima** y habría que desinstalar (se pierden las tareas). Avisa a Luis antes de cambiar de máquina/clave.

## Configuración
- `namespace`/`applicationId`: `com.luisp193.cosaspendientes`. `minSdk 24`, `targetSdk`/`compileSdk 35`, Java 17. AGP 8.5.2.
- Dependencias: appcompat, material, recyclerview, coordinatorlayout, cardview. Sin Room ni Firebase.

## Archivos (`app/src/main/java/com/luisp193/cosaspendientes/`)
| Archivo | Qué hace |
|---|---|
| `MainActivity.java` | Pantalla principal: listado, filtros (Todas / Pendientes / Hechas) con contadores, buscador, diálogo de alta/edición (plazo: Hoy, Mañana, +7 días o calendario), cámara/galería (selección múltiple), visor de fotos Anterior/Siguiente, acción **+1d**, permisos. |
| `TaskAdapter.java` | `RecyclerView`: tarjetas, miniaturas, pill `📎 N`, etiquetas de vencimiento (Vencida, Vence hoy, Vence mañana, En X días, Completada) y barra lateral de color por estado. |
| `TaskItem.java` | Modelo y JSON: `id`, `title`, `dueDateMillis`, `createdAtMillis`, `completed`, `reminderHour/Minute`, `reminderEnabled`, `calendarEventId`, `photoPaths` (y `photoPath` antiguo, que se sigue leyendo). |
| `TaskStorage.java` | Guardado offline en `SharedPreferences` (`cosas_pendientes_prefs`, clave `tasks_json`) como array JSON. |
| `PhotoUtils.java` | Copia, redimensiona (máx. 1280 px, JPEG), corrige rotación EXIF, carga y borra fotos en `files/task_photos/` (compartidas por `FileProvider`, `res/xml/file_paths.xml`). |
| `HandwritingView.java` | Lienzo S Pen: herramientas Boli, Lápiz (grafito con `BitmapShader` de papel y presión), Pluma estilo Montblanc y Pincel; 6 colores; borrador del S Pen; hoja auto-extensible y desplazamiento nativo (barra lateral, modo **✋ Mover**, 2 dedos, botones Subir/Bajar/Más hoja). Es el archivo más delicado. |
| `ReminderScheduler.java` | Alarmas exactas: aviso 1 día antes y el día del plazo a la hora elegida; canal de notificación con sonido `cosas_pendientes_sound_reminders_v1`. |
| `TaskReminderReceiver.java` | Muestra el aviso y reprograma tras `BOOT_COMPLETED`, `TIME_SET` y `TIMEZONE_CHANGED`. |
| `CalendarSyncHelper.java` | Crea/actualiza/borra el evento de la tarea en el Calendario de Android (guarda `calendarEventId`). |

Recursos: `res/layout/` (`activity_main`, `item_task`, `dialog_add_task`, `dialog_handwriting`), `res/values/` (tema «Zafiro & Porcelana», colores, textos), `res/drawable/` (botones y fondos con efecto 3D).

Permisos (`AndroidManifest.xml`): `POST_NOTIFICATIONS`, `READ/WRITE_CALENDAR`, `USE_EXACT_ALARM`, `SCHEDULE_EXACT_ALARM`, `RECEIVE_BOOT_COMPLETED`, `VIBRATE`. La cámara va por intent, sin permiso de almacenamiento.

## Cómo trabajar
1. Hacer el cambio manteniendo compatibilidad con las tareas ya guardadas.
2. Si toca recordatorios o calendario, revisar que **editar**, **+1d**, **completar** y **borrar** reprogramen o quiten la alarma y el evento.
3. Subir `versionCode`/`versionName`, compilar, copiar el APK a `releases/` y actualizar el `README.md`.
4. Commit con `(V<n>)` y push a `main` (solo cuando Luis lo pida).
