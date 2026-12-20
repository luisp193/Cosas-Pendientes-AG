package com.luisp193.cosaspendientes;

import android.content.Context;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Copia de seguridad de las tareas en un .zip:
 *  - tareas.json  → {"formato":1, "exportada": millis, "tareas":[TaskItem.toJson()...]}
 *  - fotos/<nombre>.jpg → fotos y notas S Pen de las tareas (por nombre de archivo).
 * Al importar se añaden solo las tareas cuyo id no existe ya, se copian sus fotos con
 * nombres nuevos y se conserva el id del evento de Calendario: si ese evento sigue en el
 * móvil y es de la app se actualiza (sin duplicar); si no, se crea uno nuevo.
 */
public final class BackupUtils {
    private static final String TASKS_ENTRY = "tareas.json";
    private static final String PHOTOS_PREFIX = "fotos/";
    private static final int FORMAT = 1;
    private static final long MAX_ENTRY_BYTES = 64L * 1024L * 1024L;

    private BackupUtils() {}

    public static class ImportResult {
        public final List<TaskItem> added = new ArrayList<>();
        public int skipped = 0;
    }

    public static void exportTo(Context context, List<TaskItem> tasks, Uri target) throws IOException, JSONException {
        OutputStream raw = context.getContentResolver().openOutputStream(target, "wt");
        if (raw == null) {
            throw new IOException("No se puede escribir el archivo");
        }
        try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(raw))) {
            JSONArray array = new JSONArray();
            Set<String> written = new HashSet<>();
            for (TaskItem task : tasks) {
                array.put(task.toJson());
                for (String path : task.photoPaths) {
                    File f = new File(path);
                    String name = f.getName();
                    if (!f.isFile() || !written.add(name)) {
                        continue;
                    }
                    zip.putNextEntry(new ZipEntry(PHOTOS_PREFIX + name));
                    try (InputStream in = new BufferedInputStream(new FileInputStream(f))) {
                        copy(in, zip);
                    }
                    zip.closeEntry();
                }
            }
            JSONObject root = new JSONObject();
            root.put("formato", FORMAT);
            root.put("exportada", System.currentTimeMillis());
            root.put("tareas", array);

            zip.putNextEntry(new ZipEntry(TASKS_ENTRY));
            zip.write(root.toString(2).getBytes("UTF-8"));
            zip.closeEntry();
        }
    }

    public static ImportResult importFrom(Context context, Uri source, List<TaskItem> existing) throws IOException, JSONException {
        InputStream raw = context.getContentResolver().openInputStream(source);
        if (raw == null) {
            throw new IOException("No se puede leer el archivo");
        }

        File photosDir = PhotoUtils.getPhotosDir(context);
        Map<String, String> photoByName = new HashMap<>();
        List<String> copiedPaths = new ArrayList<>();
        String tasksJson = null;

        try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(raw))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    continue;
                }
                String entryName = entry.getName();
                if (TASKS_ENTRY.equals(entryName)) {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    copyLimited(zip, bos);
                    tasksJson = bos.toString("UTF-8");
                } else if (entryName.startsWith(PHOTOS_PREFIX)) {
                    // Solo el nombre: nunca rutas del zip (evita escribir fuera de la carpeta).
                    String name = new File(entryName).getName();
                    if (name.isEmpty() || photoByName.containsKey(name)) {
                        continue;
                    }
                    File out = new File(photosDir, "task_" + UUID.randomUUID() + ".jpg");
                    try (OutputStream os = new BufferedOutputStream(new FileOutputStream(out))) {
                        copyLimited(zip, os);
                    }
                    photoByName.put(name, out.getAbsolutePath());
                    copiedPaths.add(out.getAbsolutePath());
                }
            }
        }

        if (tasksJson == null) {
            deleteAll(copiedPaths);
            throw new IOException("El archivo no es una copia de Cosas Pendientes");
        }

        Set<String> existingIds = new HashSet<>();
        for (TaskItem t : existing) {
            existingIds.add(t.id);
        }

        ImportResult result = new ImportResult();
        Set<String> usedPhotos = new HashSet<>();
        JSONArray array = new JSONObject(tasksJson).getJSONArray("tareas");
        for (int i = 0; i < array.length(); i++) {
            TaskItem src;
            try {
                src = TaskItem.fromJson(array.getJSONObject(i));
            } catch (JSONException e) {
                result.skipped++;
                continue;
            }
            if (!existingIds.add(src.id)) {
                result.skipped++;
                continue;
            }
            List<String> newPaths = new ArrayList<>();
            for (String oldPath : src.photoPaths) {
                String mapped = photoByName.get(new File(oldPath).getName());
                if (mapped != null) {
                    newPaths.add(mapped);
                    usedPhotos.add(mapped);
                }
            }
            result.added.add(new TaskItem(
                    src.id,
                    src.title,
                    src.dueDateMillis,
                    src.createdAtMillis,
                    src.completed,
                    newPaths,
                    src.reminderHour,
                    src.reminderMinute,
                    src.reminderEnabled,
                    src.calendarEventId
            ));
        }

        // Fotos de tareas que ya existían: no se quedan huérfanas en el móvil.
        for (String p : copiedPaths) {
            if (!usedPhotos.contains(p)) {
                PhotoUtils.deletePhotoFile(p);
            }
        }
        return result;
    }

    private static void deleteAll(List<String> paths) {
        for (String p : paths) {
            PhotoUtils.deletePhotoFile(p);
        }
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[16 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
    }

    private static void copyLimited(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[16 * 1024];
        long total = 0;
        int n;
        while ((n = in.read(buf)) > 0) {
            total += n;
            if (total > MAX_ENTRY_BYTES) {
                throw new IOException("Archivo demasiado grande dentro de la copia");
            }
            out.write(buf, 0, n);
        }
    }
}
