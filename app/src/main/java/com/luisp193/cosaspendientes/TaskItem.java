package com.luisp193.cosaspendientes;

import org.json.JSONException;
import org.json.JSONObject;

public class TaskItem {
    public final String id;
    public final String title;
    public final long dueDateMillis;
    public final long createdAtMillis;
    public final String photoPath;
    public boolean completed;

    public TaskItem(String id, String title, long dueDateMillis, long createdAtMillis, boolean completed, String photoPath) {
        this.id = id;
        this.title = title;
        this.dueDateMillis = dueDateMillis;
        this.createdAtMillis = createdAtMillis;
        this.completed = completed;
        this.photoPath = photoPath == null ? "" : photoPath;
    }

    public boolean hasPhoto() {
        return photoPath != null && !photoPath.isEmpty();
    }

    public JSONObject toJson() throws JSONException {
        JSONObject obj = new JSONObject();
        obj.put("id", id);
        obj.put("title", title);
        obj.put("dueDateMillis", dueDateMillis);
        obj.put("createdAtMillis", createdAtMillis);
        obj.put("completed", completed);
        obj.put("photoPath", photoPath);
        return obj;
    }

    public static TaskItem fromJson(JSONObject obj) throws JSONException {
        return new TaskItem(
                obj.getString("id"),
                obj.getString("title"),
                obj.getLong("dueDateMillis"),
                obj.getLong("createdAtMillis"),
                obj.optBoolean("completed", false),
                obj.optString("photoPath", "")
        );
    }
}
