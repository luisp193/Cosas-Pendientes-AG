package com.luisp193.cosaspendientes;

import android.app.DatePickerDialog;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public class MainActivity extends AppCompatActivity implements TaskAdapter.OnTaskActionListener {

    private enum FilterMode { ALL, PENDING, DONE }

    private TaskStorage storage;
    private TaskAdapter adapter;
    private final List<TaskItem> allTasks = new ArrayList<>();
    private FilterMode currentFilter = FilterMode.ALL;

    private TextView tvSummary;
    private View emptyState;
    private RecyclerView recyclerTasks;

    private final SimpleDateFormat displayDateFormat = new SimpleDateFormat("dd/MM/yyyy", new Locale("es", "ES"));

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        storage = new TaskStorage(this);
        allTasks.addAll(storage.loadTasks());

        tvSummary = findViewById(R.id.tvSummary);
        emptyState = findViewById(R.id.emptyState);
        recyclerTasks = findViewById(R.id.recyclerTasks);
        ChipGroup chipGroup = findViewById(R.id.chipGroupFilter);
        ExtendedFloatingActionButton fabAdd = findViewById(R.id.fabAdd);

        adapter = new TaskAdapter(this);
        recyclerTasks.setLayoutManager(new LinearLayoutManager(this));
        recyclerTasks.setAdapter(adapter);

        chipGroup.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.contains(R.id.chipPending)) {
                currentFilter = FilterMode.PENDING;
            } else if (checkedIds.contains(R.id.chipDone)) {
                currentFilter = FilterMode.DONE;
            } else {
                currentFilter = FilterMode.ALL;
            }
            refreshList();
        });

        fabAdd.setOnClickListener(v -> showAddTaskDialog());

        refreshList();
    }

    private void showAddTaskDialog() {
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_add_task, null);
        TextInputLayout tilTaskTitle = dialogView.findViewById(R.id.tilTaskTitle);
        TextInputEditText etTaskTitle = dialogView.findViewById(R.id.etTaskTitle);
        MaterialButton btnQuickToday = dialogView.findViewById(R.id.btnQuickToday);
        MaterialButton btnQuickTomorrow = dialogView.findViewById(R.id.btnQuickTomorrow);
        MaterialButton btnQuickWeek = dialogView.findViewById(R.id.btnQuickWeek);
        MaterialButton btnPickDate = dialogView.findViewById(R.id.btnPickDate);
        TextView tvDateError = dialogView.findViewById(R.id.tvDateError);

        final Long[] selectedDueMillis = new Long[]{null};

        Runnable updateDateButton = () -> {
            if (selectedDueMillis[0] != null) {
                btnPickDate.setText("Plazo: " + displayDateFormat.format(new Date(selectedDueMillis[0])));
                tvDateError.setVisibility(View.GONE);
            } else {
                btnPickDate.setText(R.string.choose_date);
            }
        };

        btnQuickToday.setOnClickListener(v -> {
            selectedDueMillis[0] = startOfDayOffset(0);
            updateDateButton.run();
        });

        btnQuickTomorrow.setOnClickListener(v -> {
            selectedDueMillis[0] = startOfDayOffset(1);
            updateDateButton.run();
        });

        btnQuickWeek.setOnClickListener(v -> {
            selectedDueMillis[0] = startOfDayOffset(7);
            updateDateButton.run();
        });

        btnPickDate.setOnClickListener(v -> {
            Calendar cal = Calendar.getInstance();
            if (selectedDueMillis[0] != null) {
                cal.setTimeInMillis(selectedDueMillis[0]);
            }
            DatePickerDialog picker = new DatePickerDialog(
                    this,
                    (view, year, month, dayOfMonth) -> {
                        Calendar picked = Calendar.getInstance();
                        picked.set(year, month, dayOfMonth, 0, 0, 0);
                        picked.set(Calendar.MILLISECOND, 0);
                        selectedDueMillis[0] = picked.getTimeInMillis();
                        updateDateButton.run();
                    },
                    cal.get(Calendar.YEAR),
                    cal.get(Calendar.MONTH),
                    cal.get(Calendar.DAY_OF_MONTH)
            );
            picker.show();
        });

        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.dialog_title)
                .setView(dialogView)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.save, null)
                .create();

        dialog.setOnShowListener(d -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String title = etTaskTitle.getText() == null ? "" : etTaskTitle.getText().toString().trim();
                boolean valid = true;

                if (title.isEmpty()) {
                    tilTaskTitle.setError(getString(R.string.error_empty_task));
                    valid = false;
                } else {
                    tilTaskTitle.setError(null);
                }

                if (selectedDueMillis[0] == null) {
                    tvDateError.setVisibility(View.VISIBLE);
                    valid = false;
                } else {
                    tvDateError.setVisibility(View.GONE);
                }

                if (!valid) {
                    return;
                }

                TaskItem newTask = new TaskItem(
                        UUID.randomUUID().toString(),
                        title,
                        selectedDueMillis[0],
                        System.currentTimeMillis(),
                        false
                );
                allTasks.add(newTask);
                storage.saveTasks(allTasks);
                refreshList();
                Toast.makeText(this, R.string.task_saved, Toast.LENGTH_SHORT).show();
                dialog.dismiss();
            });
        });

        dialog.show();
    }

    @Override
    public void onToggleCompleted(TaskItem task, boolean completed) {
        task.completed = completed;
        storage.saveTasks(allTasks);
        refreshList();
    }

    @Override
    public void onDeleteRequested(TaskItem task) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.delete_confirm_title)
                .setMessage(getString(R.string.delete_confirm_msg) + "\n\n\"" + task.title + "\"")
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.delete, (dialog, which) -> {
                    allTasks.remove(task);
                    storage.saveTasks(allTasks);
                    refreshList();
                    Toast.makeText(this, R.string.task_deleted, Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    private void refreshList() {
        List<TaskItem> filtered = new ArrayList<>();
        int pendingCount = 0;
        int doneCount = 0;

        for (TaskItem task : allTasks) {
            if (task.completed) {
                doneCount++;
            } else {
                pendingCount++;
            }

            if (currentFilter == FilterMode.ALL
                    || (currentFilter == FilterMode.PENDING && !task.completed)
                    || (currentFilter == FilterMode.DONE && task.completed)) {
                filtered.add(task);
            }
        }

        // Pending first, ordered by closest deadline; completed tasks last
        Collections.sort(filtered, (a, b) -> {
            if (a.completed != b.completed) {
                return a.completed ? 1 : -1;
            }
            int dueCompare = Long.compare(a.dueDateMillis, b.dueDateMillis);
            if (dueCompare != 0) {
                return dueCompare;
            }
            return Long.compare(b.createdAtMillis, a.createdAtMillis);
        });

        adapter.submitList(filtered);

        if (allTasks.isEmpty()) {
            tvSummary.setText(R.string.subtitle_empty);
        } else {
            tvSummary.setText(pendingCount + " pendiente(s) · " + doneCount + " hecha(s)");
        }

        boolean isEmpty = filtered.isEmpty();
        emptyState.setVisibility(isEmpty ? View.VISIBLE : View.GONE);
        recyclerTasks.setVisibility(isEmpty ? View.GONE : View.VISIBLE);
    }

    private static long startOfDayOffset(int days) {
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        cal.add(Calendar.DAY_OF_YEAR, days);
        return cal.getTimeInMillis();
    }
}
