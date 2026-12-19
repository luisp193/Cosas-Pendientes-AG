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
    public int reminderHour;
    public int reminderMinute;
    public boolean reminderEnabled;
    public long calendarEventId;

    public TaskItem(
            String id,
            String title,
            long dueDateMillis,
            long createdAtMillis,
            boolean completed,
            List<String> photoPaths,
            int reminderHour,
            int reminderMinute,
            boolean reminderEnabled,
            long calendarEventId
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
        this.reminderHour = reminderHour;
        this.reminderMinute = reminderMinute;
        this.reminderEnabled = reminderEnabled;
        this.calendarEventId = calendarEventId;
    }

    public boolean hasPhotos() {
        return !photoPaths.isEmpty();
    }

    public boolean isInCalendar() {
        return calendarEventId > 0L;
    }

    public JSONObject toJson() throws JSONException {
        JSONObject obj = new JSONObject();
        obj.put("id", id);
        obj.put("title", title);
        obj.put("dueDateMillis", dueDateMillis);
        obj.put("createdAtMillis", createdAtMillis);
        obj.put("completed", completed);
        obj.put("reminderHour", reminderHour);
        obj.put("reminderMinute", reminderMinute);
        obj.put("reminderEnabled", reminderEnabled);
        obj.put("calendarEventId", calendarEventId);

        JSONArray photosArray = new JSONArray();
        for (String path : photoPaths) {
            photosArray.put(path);
        }
        obj.put("photoPaths", photosArray);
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
                paths,
                obj.optInt("reminderHour", 9),
                obj.optInt("reminderMinute", 0),
                obj.optBoolean("reminderEnabled", true),
                obj.optLong("calendarEventId", -1L)
        );
    }
}
