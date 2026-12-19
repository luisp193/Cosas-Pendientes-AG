package com.luisp193.cosaspendientes;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.List;

public class TaskStorage {
    private static final String PREFS_NAME = "cosas_pendientes_prefs";
    private static final String KEY_TASKS = "tasks_json";

    private final SharedPreferences prefs;

    public TaskStorage(Context context) {
        this.prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public List<TaskItem> loadTasks() {
        List<TaskItem> result = new ArrayList<>();
        String raw = prefs.getString(KEY_TASKS, "[]");
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                result.add(TaskItem.fromJson(array.getJSONObject(i)));
            }
        } catch (JSONException ignored) {
            // Return whatever parsed cleanly so the app never crashes on malformed prefs
        }
        return result;
    }

    public void saveTasks(List<TaskItem> tasks) {
        JSONArray array = new JSONArray();
        for (TaskItem task : tasks) {
            try {
                array.put(task.toJson());
            } catch (JSONException ignored) {
            }
        }
        prefs.edit().putString(KEY_TASKS, array.toString()).apply();
    }
}
