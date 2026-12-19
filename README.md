# Cosas Pendientes

Aplicación Android sencilla para apuntar tareas pendientes con fecha límite (plazo), guardarlas automáticamente con la fecha de creación y consultarlas en formato listado.

## Características

- **Añadir tarea pendiente**: diálogo rápido desde el botón `+ Nueva tarea` para escribir qué quieres apuntar y elegir el plazo.
- **Fotos opcionales**: adjunta una foto desde la **Galería** o haciendo una con la **Cámara**, con miniatura en el listado y visor ampliado al tocarla.
- **Selección de plazo**: accesos rápidos (**Hoy**, **Mañana**, **+7 días**) o calendario completo (`DatePickerDialog`).
- **Guardado con fecha**: cada tarea almacena de forma persistente en el dispositivo (`SharedPreferences` + JSON) su fecha de creación y su plazo.
- **Listado organizado**: las tareas pendientes aparecen primero ordenadas por el plazo más cercano, con indicadores de estado (**Vencida**, **Vence hoy**, **Vence mañana**, **En X días**, **Completada**).
- **Filtros y acciones**: filtra por *Todas*, *Pendientes* o *Hechas*, marca tareas como completadas o elimínalas con confirmación.

## Compilar la APK

Requisitos: JDK 17+ y Android SDK (API 35).

```bash
gradle assembleDebug
```

El archivo APK generado queda en:

```text
app/build/outputs/apk/debug/CosasPendientes_V<version>.apk
```

Por ejemplo, para la versión 2: `CosasPendientes_V2.apk`.
