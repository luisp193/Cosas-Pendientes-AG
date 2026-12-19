package com.luisp193.cosaspendientes;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class TaskItem {
    public final String id;
    public String title;
    public long dueDateMillis;
    public final long createdAtMillis;
    public final List<String> photoPaths;
    public boolean completed;

    public TaskItem(
            String id,
            String title,
            long dueDateMillis,
            long createdAtMillis,
            boolean completed,
            List<String> photoPaths
    ) {
        this.id = id;
        this.title = title;
        this.dueDateMillis = dueDateMillis;
        this.createdAtMillis = createdAtMillis;
        this.completed = completed;
        this.photoPaths = new ArrayList<>();
        if (photoPaths != null) {
            for (String p : photoPaths) {
                if (p != null && !p.isEmpty()) {
                    this.photoPaths.add(p);
                }
            }
        }
    }

    public boolean hasPhotos() {
        return !photoPaths.isEmpty();
    }

    public JSONObject toJson() throws JSONException {
        JSONObject obj = new JSONObject();
        obj.put("id", id);
        obj.put("title", title);
        obj.put("dueDateMillis", dueDateMillis);
        obj.put("createdAtMillis", createdAtMillis);
        obj.put("completed", completed);

        JSONArray photosArray = new JSONArray();
        for (String path : photoPaths) {
            photosArray.put(path);
        }
        obj.put("photoPaths", photosArray);
        // Keep legacy field populated with first photo for seamless downgrades/compatibility
        obj.put("photoPath", photoPaths.isEmpty() ? "" : photoPaths.get(0));
        return obj;
    }

    public static TaskItem fromJson(JSONObject obj) throws JSONException {
        List<String> paths = new ArrayList<>();
        JSONArray arr = obj.optJSONArray("photoPaths");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                String p = arr.optString(i, "");
                if (!p.isEmpty()) {
                    paths.add(p);
                }
            }
        } else {
            // Migrate legacy single photoPath from V1-V6
            String legacy = obj.optString("photoPath", "");
            if (!legacy.isEmpty()) {
                paths.add(legacy);
            }
        }

        return new TaskItem(
                obj.getString("id"),
                obj.getString("title"),
                obj.getLong("dueDateMillis"),
                obj.getLong("createdAtMillis"),
                obj.optBoolean("completed", false),
                paths
        );
    }
}
