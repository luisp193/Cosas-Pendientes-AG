package com.luisp193.cosaspendientes;

import android.app.DatePickerDialog;
import android.content.ActivityNotFoundException;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.io.File;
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

    // State for the active "add task" dialog photo / S Pen note attachment
    private String pendingPhotoPath = null;
    private boolean pendingIsHandwritten = false;
    private String tempCameraPath = null;
    private ImageView activePreviewImage = null;
    private View activePreviewContainer = null;

    private ActivityResultLauncher<String> galleryLauncher;
    private ActivityResultLauncher<Uri> cameraLauncher;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        galleryLauncher = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            if (uri == null) {
                return;
            }
            String savedPath = PhotoUtils.saveResizedFromUri(this, uri);
            if (savedPath == null) {
                Toast.makeText(this, R.string.error_photo_save, Toast.LENGTH_SHORT).show();
                return;
            }
            replacePendingPhoto(savedPath, false);
        });

        cameraLauncher = registerForActivityResult(new ActivityResultContracts.TakePicture(), success -> {
            if (success && tempCameraPath != null) {
                Uri uri = Uri.fromFile(new File(tempCameraPath));
                String resizedPath = PhotoUtils.saveResizedFromUri(this, uri);
                PhotoUtils.deletePhotoFile(tempCameraPath);
                tempCameraPath = null;
                if (resizedPath == null) {
                    Toast.makeText(this, R.string.error_photo_save, Toast.LENGTH_SHORT).show();
                    return;
                }
                replacePendingPhoto(resizedPath, false);
            } else {
                PhotoUtils.deletePhotoFile(tempCameraPath);
                tempCameraPath = null;
            }
        });

        storage = new TaskStorage(this);
        allTasks.addAll(storage.loadTasks());

        View headerLayout = findViewById(R.id.headerLayout);
        tvSummary = findViewById(R.id.tvSummary);
        emptyState = findViewById(R.id.emptyState);
        recyclerTasks = findViewById(R.id.recyclerTasks);
        ChipGroup chipGroup = findViewById(R.id.chipGroupFilter);
        ExtendedFloatingActionButton fabAdd = findViewById(R.id.fabAdd);

        // Respect Android system bars (status bar & 3-button / gesture navigation bar)
        applySystemBarInsets(headerLayout, recyclerTasks, fabAdd);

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

    private void applySystemBarInsets(View headerLayout, RecyclerView list, View fab) {
        final int baseHeaderTop = headerLayout.getPaddingTop();
        final int baseListBottom = list.getPaddingBottom();
        final ViewGroup.MarginLayoutParams fabParams = (ViewGroup.MarginLayoutParams) fab.getLayoutParams();
        final int baseFabBottom = fabParams.bottomMargin;
        final int baseFabEnd = fabParams.getMarginEnd();

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(android.R.id.content), (v, windowInsets) -> {
            Insets bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout()
            );

            headerLayout.setPadding(
                    headerLayout.getPaddingLeft(),
                    baseHeaderTop + bars.top,
                    headerLayout.getPaddingRight(),
                    headerLayout.getPaddingBottom()
            );

            list.setPadding(
                    list.getPaddingLeft(),
                    list.getPaddingTop(),
                    list.getPaddingRight(),
                    baseListBottom + bars.bottom
            );

            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) fab.getLayoutParams();
            lp.bottomMargin = baseFabBottom + bars.bottom;
            lp.setMarginEnd(baseFabEnd + bars.right);
            fab.setLayoutParams(lp);

            return windowInsets;
        });
    }

    private void replacePendingPhoto(String newPath, boolean isHandwritten) {
        if (pendingPhotoPath != null && !pendingPhotoPath.equals(newPath)) {
            PhotoUtils.deletePhotoFile(pendingPhotoPath);
        }
        pendingPhotoPath = newPath;
        pendingIsHandwritten = (newPath != null) && isHandwritten;
        updateActivePhotoPreview();
    }

    private void updateActivePhotoPreview() {
        if (activePreviewContainer == null || activePreviewImage == null) {
            return;
        }
        if (pendingPhotoPath != null) {
            Bitmap bmp = PhotoUtils.loadBitmapFromPath(pendingPhotoPath, 720);
            if (bmp != null) {
                activePreviewImage.setImageBitmap(bmp);
                activePreviewContainer.setVisibility(View.VISIBLE);
                return;
            }
        }
        activePreviewImage.setImageDrawable(null);
        activePreviewContainer.setVisibility(View.GONE);
    }

    private void launchCamera() {
        File photoFile = PhotoUtils.createTempPhotoFile(this);
        tempCameraPath = photoFile.getAbsolutePath();
        Uri photoUri = FileProvider.getUriForFile(
                this,
                getPackageName() + ".fileprovider",
                photoFile
        );
        try {
            cameraLauncher.launch(photoUri);
        } catch (ActivityNotFoundException e) {
            PhotoUtils.deletePhotoFile(tempCameraPath);
            tempCameraPath = null;
            Toast.makeText(this, R.string.error_no_camera, Toast.LENGTH_SHORT).show();
        }
    }

    private void showHandwritingDialog() {
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_handwriting, null);
        HandwritingView handwritingView = view.findViewById(R.id.handwritingView);
        TextView tvToolDesc = view.findViewById(R.id.tvToolDesc);
        ChipGroup chipGroupTools = view.findViewById(R.id.chipGroupTools);
        SwitchMaterial switchStylusOnly = view.findViewById(R.id.switchStylusOnly);
        MaterialButton btnUndo = view.findViewById(R.id.btnUndoStroke);
        MaterialButton btnClear = view.findViewById(R.id.btnClearCanvas);

        chipGroupTools.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.contains(R.id.chipToolPencil)) {
                handwritingView.setToolType(HandwritingView.ToolType.PENCIL);
                tvToolDesc.setText(R.string.tool_desc_pencil);
            } else if (checkedIds.contains(R.id.chipToolFountain)) {
                handwritingView.setToolType(HandwritingView.ToolType.FOUNTAIN);
                tvToolDesc.setText(R.string.tool_desc_fountain);
            } else if (checkedIds.contains(R.id.chipToolBrush)) {
                handwritingView.setToolType(HandwritingView.ToolType.BRUSH);
                tvToolDesc.setText(R.string.tool_desc_brush);
            } else {
                handwritingView.setToolType(HandwritingView.ToolType.PEN);
                tvToolDesc.setText(R.string.tool_desc_pen);
            }
        });

        int[] swatchIds = new int[]{
                R.id.colorBlack, R.id.colorBlue, R.id.colorRed,
                R.id.colorGreen, R.id.colorOrange, R.id.colorPurple
        };
        int[] swatchColors = new int[]{
                Color.parseColor("#0F172A"),
                Color.parseColor("#2563EB"),
                Color.parseColor("#DC2626"),
                Color.parseColor("#059669"),
                Color.parseColor("#EA580C"),
                Color.parseColor("#7C3AED")
        };
        View[] swatchViews = new View[swatchIds.length];
        for (int i = 0; i < swatchIds.length; i++) {
            swatchViews[i] = view.findViewById(swatchIds[i]);
        }

        Runnable[] updateSwatches = new Runnable[1];
        final int[] selectedColorIndex = new int[]{0};
        updateSwatches[0] = () -> {
            float density = getResources().getDisplayMetrics().density;
            for (int i = 0; i < swatchViews.length; i++) {
                GradientDrawable circle = new GradientDrawable();
                circle.setShape(GradientDrawable.OVAL);
                circle.setColor(swatchColors[i]);
                if (i == selectedColorIndex[0]) {
                    circle.setStroke((int) (3 * density), Color.parseColor("#93C5FD"));
                } else {
                    circle.setStroke((int) (1 * density), Color.parseColor("#CBD5E1"));
                }
                swatchViews[i].setBackground(circle);
            }
        };
        updateSwatches[0].run();

        for (int i = 0; i < swatchViews.length; i++) {
            final int index = i;
            swatchViews[i].setOnClickListener(v -> {
                selectedColorIndex[0] = index;
                handwritingView.setInkColor(swatchColors[index]);
                updateSwatches[0].run();
            });
        }

        switchStylusOnly.setOnCheckedChangeListener((buttonView, isChecked) ->
                handwritingView.setStylusOnly(isChecked));
        btnUndo.setOnClickListener(v -> handwritingView.undo());
        btnClear.setOnClickListener(v -> handwritingView.clear());

        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.spen_dialog_title)
                .setView(view)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.spen_use_note, null)
                .create();

        dialog.setOnShowListener(d ->
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                    if (!handwritingView.hasContent()) {
                        Toast.makeText(this, R.string.spen_empty, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    Bitmap bitmap = handwritingView.exportToBitmap();
                    String savedPath = PhotoUtils.saveBitmap(this, bitmap);
                    if (savedPath == null) {
                        Toast.makeText(this, R.string.error_photo_save, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    replacePendingPhoto(savedPath, true);
                    dialog.dismiss();
                })
        );

        dialog.show();
    }

    private void showAddTaskDialog() {
        pendingPhotoPath = null;
        pendingIsHandwritten = false;

        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_add_task, null);
        TextInputLayout tilTaskTitle = dialogView.findViewById(R.id.tilTaskTitle);
        TextInputEditText etTaskTitle = dialogView.findViewById(R.id.etTaskTitle);

        // Enable native Android Stylus Handwriting-to-Text for S Pen on Android 14+ (S25 Ultra)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            etTaskTitle.setAutoHandwritingEnabled(true);
        }

        MaterialButton btnQuickToday = dialogView.findViewById(R.id.btnQuickToday);
        MaterialButton btnQuickTomorrow = dialogView.findViewById(R.id.btnQuickTomorrow);
        MaterialButton btnQuickWeek = dialogView.findViewById(R.id.btnQuickWeek);
        MaterialButton btnPickDate = dialogView.findViewById(R.id.btnPickDate);
        TextView tvDateError = dialogView.findViewById(R.id.tvDateError);
        MaterialButton btnPickGallery = dialogView.findViewById(R.id.btnPickGallery);
        MaterialButton btnTakePhoto = dialogView.findViewById(R.id.btnTakePhoto);
        MaterialButton btnWriteSPen = dialogView.findViewById(R.id.btnWriteSPen);
        MaterialButton btnRemovePhoto = dialogView.findViewById(R.id.btnRemovePhoto);

        activePreviewContainer = dialogView.findViewById(R.id.photoPreviewContainer);
        activePreviewImage = dialogView.findViewById(R.id.ivPhotoPreview);

        final Long[] selectedDueMillis = new Long[]{null};
        final boolean[] savedSuccessfully = new boolean[]{false};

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

        btnPickGallery.setOnClickListener(v -> galleryLauncher.launch("image/*"));
        btnTakePhoto.setOnClickListener(v -> launchCamera());
        btnWriteSPen.setOnClickListener(v -> showHandwritingDialog());
        btnRemovePhoto.setOnClickListener(v -> replacePendingPhoto(null, false));

        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.dialog_title)
                .setView(dialogView)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.save, null)
                .create();

        dialog.setOnDismissListener(d -> {
            if (!savedSuccessfully[0] && pendingPhotoPath != null) {
                PhotoUtils.deletePhotoFile(pendingPhotoPath);
            }
            pendingPhotoPath = null;
            pendingIsHandwritten = false;
            activePreviewImage = null;
            activePreviewContainer = null;
        });

        dialog.setOnShowListener(d -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String title = etTaskTitle.getText() == null ? "" : etTaskTitle.getText().toString().trim();
                boolean valid = true;

                // Allow saving without typing if an S Pen note or photo is attached
                if (title.isEmpty()) {
                    if (pendingPhotoPath != null) {
                        title = getString(pendingIsHandwritten
                                ? R.string.default_handwritten_title
                                : R.string.default_photo_title);
                        tilTaskTitle.setError(null);
                    } else {
                        tilTaskTitle.setError(getString(R.string.error_empty_task));
                        valid = false;
                    }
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
                        false,
                        pendingPhotoPath
                );
                savedSuccessfully[0] = true;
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
                    if (task.hasPhoto()) {
                        PhotoUtils.deletePhotoFile(task.photoPath);
                    }
                    allTasks.remove(task);
                    storage.saveTasks(allTasks);
                    refreshList();
                    Toast.makeText(this, R.string.task_deleted, Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    @Override
    public void onPhotoClicked(TaskItem task) {
        Bitmap bmp = PhotoUtils.loadBitmapFromPath(task.photoPath, 1280);
        if (bmp == null) {
            return;
        }
        ImageView fullView = new ImageView(this);
        fullView.setAdjustViewBounds(true);
        fullView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        fullView.setImageBitmap(bmp);
        int pad = (int) (12 * getResources().getDisplayMetrics().density);
        fullView.setPadding(pad, pad, pad, pad);
        fullView.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        new MaterialAlertDialogBuilder(this)
                .setTitle(task.title)
                .setView(fullView)
                .setPositiveButton(R.string.close, null)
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
