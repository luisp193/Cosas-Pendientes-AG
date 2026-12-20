# Cosas Pendientes

Aplicación Android sencilla para apuntar tareas pendientes con fecha límite (plazo), adjuntar fotos opcionales, guardarlas automáticamente con la fecha de creación y consultarlas en formato listado.

## Descargar APK

| Versión | Archivo | Novedades |
| --- | --- | --- |
| **V12** (`1.11.0`) — Actual | [CosasPendientes_V12.apk](https://github.com/luisp193/Cosas-Pendientes-AG/raw/main/releases/CosasPendientes_V12.apk) | **Copia de seguridad**: botón ☁ en la cabecera para **exportar** todas las tareas con sus fotos y notas S Pen a un `.zip` e **importarlas** después (sin duplicar). **Lápiz más realista**: el tono cambia dentro del trazo según la presión (más oscuro) y la velocidad (más claro), y con poca presión deja ver más el grano del papel. Nueva firma fija: **hay que desinstalar la V11 una vez** (ver abajo) |
| **V11** (`1.10.0`) | [CosasPendientes_V11.apk](https://github.com/luisp193/Cosas-Pendientes-AG/raw/main/releases/CosasPendientes_V11.apk) | **Desplazamiento nativo con el propio S Pen** dentro del lienzo (sin conflictos de `ScrollView`): barra deslizante lateral derecha arrastrable con el S Pen, botón 3D **`✋ Mover`** para arrastrar la hoja con el S Pen, 1 dedo en *Solo S Pen*, 2 dedos siempre y botones `↑ Subir / ↓ Bajar / + Más hoja` |
| **V10** (`1.9.0`) | [CosasPendientes_V10.apk](https://github.com/luisp193/Cosas-Pendientes-AG/raw/main/releases/CosasPendientes_V10.apk) | Hoja extensible al escribir con S Pen + **Lápiz de grafito limpio sin salpicaduras** |
| **V9** (`1.8.0`) | [CosasPendientes_V9.apk](https://github.com/luisp193/Cosas-Pendientes-AG/raw/main/releases/CosasPendientes_V9.apk) | Rediseño completo **Zafiro & Porcelana** + **Sistema 3D táctil** (botones, menús, filtros y tarjetas con volumen, brillo superior y efecto físico al pulsar), barra de progreso en cabecera, buscador rápido compatible con S Pen, contadores vivos en filtros, barra lateral semántica de 5 estados, acción rápida **+1d** (reprograma alarma y Calendario) y pill de adjuntos `📎 N` |
| **V8** (`1.7.0`) | [CosasPendientes_V8.apk](https://github.com/luisp193/Cosas-Pendientes-AG/raw/main/releases/CosasPendientes_V8.apk) | **Autoapuntado en el Calendario Android** + **avisos con sonido** (desde la app y desde el calendario) cuando falte 1 día (*para mañana*) y el día del plazo, hora de aviso personalizable, botón de prueba de sonido y reprogramación tras reiniciar el móvil |
| **V7** (`1.6.0`) | [CosasPendientes_V7.apk](https://github.com/luisp193/Cosas-Pendientes-AG/raw/main/releases/CosasPendientes_V7.apk) | Corrige pérdida de foto al escribir con S Pen; **múltiples fotos y notas S Pen** por tarea (con selección múltiple en galería y visor Anterior/Siguiente), **edición completa de tareas** (texto, plazo y adjuntos) y corrección de rotación EXIF |
| **V6** (`1.5.0`) | [CosasPendientes_V6.apk](https://github.com/luisp193/Cosas-Pendientes-AG/raw/main/releases/CosasPendientes_V6.apk) | **Lápiz de grafito real** (trazo continuo enmascarado píxel a píxel con textura real de papel rugoso mediante `BitmapShader`, presión HB→4B, capas acumulables y sombreado inclinado S Pen) + proporciones refinadas de **Pluma estilo Montblanc** |
| **V5** (`1.4.0`) | [CosasPendientes_V5.apk](https://github.com/luisp193/Cosas-Pendientes-AG/raw/main/releases/CosasPendientes_V5.apk) | Motor realista de trazos: Pluma estilo Montblanc, Lápiz, Boli y Pincel |
| **V4** (`1.3.0`) | [CosasPendientes_V4.apk](https://github.com/luisp193/Cosas-Pendientes-AG/raw/main/releases/CosasPendientes_V4.apk) | Selector de herramientas (**Boli**, **Lápiz**, **Pluma**, **Pincel**) y paleta de 6 colores básicos en el lienzo S Pen |
| **V3** (`1.2.0`) | [CosasPendientes_V3.apk](https://github.com/luisp193/Cosas-Pendientes-AG/raw/main/releases/CosasPendientes_V3.apk) | Botón `+ Nueva tarea` ajustado sobre la barra de botones de Android y soporte para **S Pen** (escritura a texto y lienzo manuscrito) |
| **V2** (`1.1.0`) | [CosasPendientes_V2.apk](https://github.com/luisp193/Cosas-Pendientes-AG/raw/main/releases/CosasPendientes_V2.apk) | Fotos opcionales desde Galería o Cámara, miniatura y visor ampliado |
| **V1** (`1.0.0`) | [CosasPendientes_V1.apk](https://github.com/luisp193/Cosas-Pendientes-AG/raw/main/releases/CosasPendientes_V1.apk) | Versión inicial con tareas, plazos, guardado con fecha y listado |

### Cómo instalarla en Android

1. Descarga el archivo `.apk` más reciente (`CosasPendientes_V12.apk`) desde tu móvil.
2. Ábrelo desde las notificaciones o el gestor de archivos.
3. Si Android lo solicita, permite instalar aplicaciones de orígenes desconocidos para tu navegador o gestor de archivos.
4. Para actualizar desde una versión anterior, instala la nueva APK encima sin desinstalar la app para conservar tus tareas guardadas.

> **Paso de V11 a V12 (solo una vez):** desde la V12 la app va firmada con una clave fija nueva, así que Android no deja instalarla encima de la V11. Apunta tus tareas, desinstala la V11 e instala la V12. A partir de la V12 cada versión se instala encima sin perder nada, y puedes hacer una copia con **☁ → Exportar copia** antes de cualquier cambio.

## Características

- **Añadir tarea pendiente**: diálogo rápido desde el botón `+ Nueva tarea` para escribir qué quieres apuntar y elegir el plazo.
- **Selección de plazo**: accesos rápidos (**Hoy**, **Mañana**, **+7 días**) o calendario completo (`DatePickerDialog`).
- **Fotos opcionales**: adjunta una foto desde la **Galería** o haciendo una con la **Cámara** (sin permisos extra de almacenamiento), con vista previa, botón para quitarla, miniatura en el listado y visor ampliado al tocarla.
- **Guardado local con fecha**: cada tarea se guarda en el dispositivo (`SharedPreferences` + JSON) junto con su fecha de creación (`Guardada el dd/MM/yyyy HH:mm`) y su plazo (`dd/MM/yyyy`). Las fotos se copian y redimensionan (máx. 1280 px, JPEG) en el almacenamiento interno de la app.
- **Listado organizado**: las tareas pendientes aparecen primero ordenadas por el plazo más cercano, con indicadores de color (**Vencida**, **Vence hoy**, **Vence mañana**, **En X días**, **Completada**).
- **Copia de seguridad**: botón ☁ en la cabecera → *Exportar copia (.zip)* guarda todas las tareas con sus fotos y notas S Pen donde elijas (Drive, Descargas…); *Importar copia* las añade sin duplicar las que ya existen y vuelve a programar avisos y Calendario.
- **Filtros y gestión**: filtra por *Todas*, *Pendientes* o *Hechas*, marca tareas como completadas o elimínalas con confirmación (borrando también su foto asociada).

## Convención de versiones

Las APKs generadas por Gradle usan automáticamente el formato:

```text
CosasPendientes_V<x>.apk
```

donde `<x>` es el `versionCode` configurado en `app/build.gradle` (por ejemplo, `CosasPendientes_V2.apk`).

## Compilar la APK

Requisitos: JDK 17+ y Android SDK (API 35).

```bash
gradle assembleDebug
```

El archivo APK generado queda en:

```text
app/build/outputs/apk/debug/CosasPendientes_V<version>.apk
```

## Estructura del proyecto

- `app/src/main/java/com/luisp193/cosaspendientes/MainActivity.java` — pantalla principal, diálogo de alta, selector de fechas, filtros, cámara/galería y visor de fotos.
- `app/src/main/java/com/luisp193/cosaspendientes/TaskAdapter.java` — adaptador del `RecyclerView`, miniaturas y etiquetas de vencimiento.
- `app/src/main/java/com/luisp193/cosaspendientes/TaskStorage.java` — persistencia local offline (`SharedPreferences` + JSON).
- `app/src/main/java/com/luisp193/cosaspendientes/TaskItem.java` — modelo de datos de cada tarea.
- `app/src/main/java/com/luisp193/cosaspendientes/BackupUtils.java` — exportar/importar la copia de seguridad `.zip` (`tareas.json` + `fotos/`).
- `app/src/main/java/com/luisp193/cosaspendientes/PhotoUtils.java` — guardado, redimensionado, carga y borrado de fotos internas.
- `releases/` — APKs compiladas listas para descargar.
