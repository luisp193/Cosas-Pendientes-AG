package com.luisp193.cosaspendientes;

import android.Manifest;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.ActivityNotFoundException;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.PopupMenu;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.card.MaterialCardView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

public class MainActivity extends AppCompatActivity implements TaskAdapter.OnTaskActionListener {

    private enum FilterMode { ALL, PENDING, DONE }

    private TaskStorage storage;
    private TaskAdapter adapter;
    private final List<TaskItem> allTasks = new ArrayList<>();
    private FilterMode currentFilter = FilterMode.ALL;
    private String searchQuery = "";

    private TextView tvSummary;
    private View layoutProgress;
    private ProgressBar progressTasks;
    private TextView tvProgressPercent;
    private Button btnFilterAll;
    private Button btnFilterPending;
    private Button btnFilterDone;
    private View emptyState;
    private TextView tvEmptyTitle;
    private TextView tvEmptyDesc;
    private RecyclerView recyclerTasks;

    private final SimpleDateFormat displayDateFormat = new SimpleDateFormat("dd/MM/yyyy", new Locale("es", "ES"));

    // State for the active add/edit task dialog — supports MULTIPLE photos + S Pen notes simultaneously
    private final List<String> pendingAttachments = new ArrayList<>();
    private final Set<String> sessionCreatedFiles = new HashSet<>();
    private boolean sessionAddedHandwritten = false;
    private String tempCameraPath = null;
    private View activeAttachmentsSection = null;
    private TextView activeAttachmentsCount = null;
    private LinearLayout activeAttachmentsStrip = null;

    private ActivityResultLauncher<String> galleryLauncher;
    private ActivityResultLauncher<Uri> cameraLauncher;
    private ActivityResultLauncher<String[]> permissionsLauncher;
    private ActivityResultLauncher<String> exportLauncher;
    private ActivityResultLauncher<String[]> importLauncher;
    private boolean sendTestAlertAfterPermission = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        ReminderScheduler.ensureChannel(this);

        permissionsLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestMultiplePermissions(),
                results -> {
                    syncUnsyncedPendingTasksToCalendar();
                    ReminderScheduler.rescheduleAll(this);
                    if (sendTestAlertAfterPermission) {
                        sendTestAlertAfterPermission = false;
                        if (ReminderScheduler.hasNotificationPermission(this)) {
                            ReminderScheduler.showTestNotification(this);
                            Toast.makeText(this, R.string.test_alert_sent, Toast.LENGTH_SHORT).show();
                        } else {
                            Toast.makeText(this, R.string.permissions_needed_hint, Toast.LENGTH_LONG).show();
                        }
                    }
                }
        );

        // Support selecting 1 OR multiple photos from Gallery without overwriting existing attachments
        galleryLauncher = registerForActivityResult(new ActivityResultContracts.GetMultipleContents(), uris -> {
            if (uris == null || uris.isEmpty()) {
                return;
            }
            int added = 0;
            for (Uri uri : uris) {
                if (uri == null) {
                    continue;
                }
                String savedPath = PhotoUtils.saveResizedFromUri(this, uri);
                if (savedPath != null) {
                    appendPendingAttachment(savedPath, false);
                    added++;
                }
            }
            if (added == 0) {
                Toast.makeText(this, R.string.error_photo_save, Toast.LENGTH_SHORT).show();
            }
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
                appendPendingAttachment(resizedPath, false);
            } else {
                PhotoUtils.deletePhotoFile(tempCameraPath);
                tempCameraPath = null;
            }
        });

        exportLauncher = registerForActivityResult(
                new ActivityResultContracts.CreateDocument("application/zip"),
                uri -> { if (uri != null) exportBackup(uri); });
        importLauncher = registerForActivityResult(
                new ActivityResultContracts.OpenDocument(),
                uri -> { if (uri != null) importBackup(uri); });

        storage = new TaskStorage(this);
        allTasks.addAll(storage.loadTasks());

        View headerLayout = findViewById(R.id.headerLayout);
        tvSummary = findViewById(R.id.tvSummary);
        layoutProgress = findViewById(R.id.layoutProgress);
        progressTasks = findViewById(R.id.progressTasks);
        tvProgressPercent = findViewById(R.id.tvProgressPercent);
        btnFilterAll = findViewById(R.id.btnFilterAll);
        btnFilterPending = findViewById(R.id.btnFilterPending);
        btnFilterDone = findViewById(R.id.btnFilterDone);
        EditText etSearch = findViewById(R.id.etSearch);
        ImageButton btnClearSearch = findViewById(R.id.btnClearSearch);
        emptyState = findViewById(R.id.emptyState);
        tvEmptyTitle = findViewById(R.id.tvEmptyTitle);
        tvEmptyDesc = findViewById(R.id.tvEmptyDesc);
        recyclerTasks = findViewById(R.id.recyclerTasks);
        View fabAdd = findViewById(R.id.fabAdd);
        ImageButton btnTestAlert = findViewById(R.id.btnTestAlert);
        ImageButton btnBackup = findViewById(R.id.btnBackup);
        btnBackup.setOnClickListener(this::showBackupMenu);

        applySystemBarInsets(headerLayout, recyclerTasks, fabAdd);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            etSearch.setAutoHandwritingEnabled(true);
        }

        adapter = new TaskAdapter(this);
        recyclerTasks.setLayoutManager(new LinearLayoutManager(this));
        recyclerTasks.setAdapter(adapter);

        btnFilterAll.setOnClickListener(v -> {
            currentFilter = FilterMode.ALL;
            refreshList();
        });
        btnFilterPending.setOnClickListener(v -> {
            currentFilter = FilterMode.PENDING;
            refreshList();
        });
        btnFilterDone.setOnClickListener(v -> {
            currentFilter = FilterMode.DONE;
            refreshList();
        });

        etSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchQuery = s == null ? "" : s.toString().trim();
                btnClearSearch.setVisibility(searchQuery.isEmpty() ? View.GONE : View.VISIBLE);
                refreshList();
            }

            @Override
            public void afterTextChanged(Editable s) { }
        });

        btnClearSearch.setOnClickListener(v -> etSearch.setText(""));

        fabAdd.setOnClickListener(v -> showTaskDialog(null));

        btnTestAlert.setOnClickListener(v -> {
            if (!hasAllAlertPermissions()) {
                sendTestAlertAfterPermission = true;
                requestMissingAlertPermissions();
            } else {
                ReminderScheduler.showTestNotification(this);
                Toast.makeText(this, R.string.test_alert_sent, Toast.LENGTH_SHORT).show();
            }
        });

        refreshList();

        // Request Notifications & Calendar permissions proactively so auto-calendar + sound work immediately
        if (!hasAllAlertPermissions()) {
            requestMissingAlertPermissions();
        } else {
            syncUnsyncedPendingTasksToCalendar();
            ReminderScheduler.rescheduleAll(this);
        }
    }

    // --- Copia de seguridad (exportar / importar .zip) ---

    private void showBackupMenu(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(0, 1, 0, R.string.backup_export);
        menu.getMenu().add(0, 2, 1, R.string.backup_import);
        menu.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == 1) {
                if (allTasks.isEmpty()) {
                    Toast.makeText(this, R.string.backup_empty, Toast.LENGTH_SHORT).show();
                } else {
                    String stamp = new SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(new Date());
                    exportLauncher.launch("CosasPendientes_" + stamp + ".zip");
                }
            } else {
                importLauncher.launch(new String[]{"application/zip", "application/octet-stream", "*/*"});
            }
            return true;
        });
        menu.show();
    }

    private void exportBackup(Uri uri) {
        Toast.makeText(this, R.string.backup_exporting, Toast.LENGTH_SHORT).show();
        final List<TaskItem> snapshot = new ArrayList<>(allTasks);
        new Thread(() -> {
            boolean ok;
            try {
                BackupUtils.exportTo(this, snapshot, uri);
                ok = true;
            } catch (Exception e) {
                ok = false;
            }
            final boolean success = ok;
            runOnUiThread(() -> Toast.makeText(this,
                    success ? getString(R.string.backup_export_ok, snapshot.size())
                            : getString(R.string.backup_export_error),
                    Toast.LENGTH_LONG).show());
        }).start();
    }

    private void importBackup(Uri uri) {
        Toast.makeText(this, R.string.backup_importing, Toast.LENGTH_SHORT).show();
        final List<TaskItem> snapshot = new ArrayList<>(allTasks);
        new Thread(() -> {
            BackupUtils.ImportResult result;
            try {
                result = BackupUtils.importFrom(this, uri, snapshot);
            } catch (Exception e) {
                result = null;
            }
            final BackupUtils.ImportResult r = result;
            runOnUiThread(() -> {
                if (r == null) {
                    Toast.makeText(this, R.string.backup_import_error, Toast.LENGTH_LONG).show();
                    return;
                }
                for (TaskItem task : r.added) {
                    if (task.reminderEnabled && !task.completed) {
                        task.calendarEventId = CalendarSyncHelper.upsertTaskEvent(this, task);
                        ReminderScheduler.scheduleForTask(this, task);
                    }
                }
                allTasks.addAll(r.added);
                storage.saveTasks(allTasks);
                refreshList();
                Toast.makeText(this, getString(R.string.backup_import_ok, r.added.size(), r.skipped),
                        Toast.LENGTH_LONG).show();
            });
        }).start();
    }

    private boolean hasAllAlertPermissions() {
        return ReminderScheduler.hasNotificationPermission(this)
                && CalendarSyncHelper.hasCalendarPermission(this);
    }

    private void requestMissingAlertPermissions() {
        List<String> needed = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && !ReminderScheduler.hasNotificationPermission(this)) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (!CalendarSyncHelper.hasCalendarPermission(this)) {
            needed.add(Manifest.permission.READ_CALENDAR);
            needed.add(Manifest.permission.WRITE_CALENDAR);
        }
        if (!needed.isEmpty()) {
            permissionsLauncher.launch(needed.toArray(new String[0]));
        }
    }

    private void syncUnsyncedPendingTasksToCalendar() {
        if (!CalendarSyncHelper.hasCalendarPermission(this)) {
            return;
        }
        boolean changed = false;
        for (TaskItem task : allTasks) {
            if (!task.completed && task.reminderEnabled && !task.isInCalendar()) {
                long eventId = CalendarSyncHelper.upsertTaskEvent(this, task);
                if (eventId > 0L) {
                    task.calendarEventId = eventId;
                    changed = true;
                }
            }
        }
        if (changed) {
            storage.saveTasks(allTasks);
            refreshList();
        }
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

    private void appendPendingAttachment(String newPath, boolean isHandwritten) {
        if (newPath == null || newPath.isEmpty()) {
            return;
        }
        pendingAttachments.add(newPath);
        sessionCreatedFiles.add(newPath);
        if (isHandwritten) {
            sessionAddedHandwritten = true;
        }
        refreshActiveAttachmentsStrip();
    }

    private void removePendingAttachmentAt(int index) {
        if (index < 0 || index >= pendingAttachments.size()) {
            return;
        }
        String removed = pendingAttachments.remove(index);
        if (sessionCreatedFiles.remove(removed)) {
            PhotoUtils.deletePhotoFile(removed);
        }
        refreshActiveAttachmentsStrip();
    }

    private void refreshActiveAttachmentsStrip() {
        if (activeAttachmentsSection == null || activeAttachmentsStrip == null || activeAttachmentsCount == null) {
            return;
        }
        activeAttachmentsStrip.removeAllViews();

        if (pendingAttachments.isEmpty()) {
            activeAttachmentsSection.setVisibility(View.GONE);
            return;
        }

        activeAttachmentsSection.setVisibility(View.VISIBLE);
        int count = pendingAttachments.size();
        activeAttachmentsCount.setText(count == 1 ? "1 archivo adjunto" : count + " archivos adjuntos");

        float density = getResources().getDisplayMetrics().density;
        int cardSize = (int) (96 * density);
        int marginEnd = (int) (10 * density);
        int badgeSize = (int) (26 * density);
        int badgeMargin = (int) (4 * density);
        int strokeColor = ContextCompat.getColor(this, R.color.card_stroke);

        for (int i = 0; i < pendingAttachments.size(); i++) {
            String path = pendingAttachments.get(i);
            Bitmap thumb = PhotoUtils.loadBitmapFromPath(path, 360);
            if (thumb == null) {
                continue;
            }

            MaterialCardView card = new MaterialCardView(this);
            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(cardSize, cardSize);
            cardLp.setMarginEnd(marginEnd);
            card.setLayoutParams(cardLp);
            card.setRadius(10 * density);
            card.setCardElevation(1.5f * density);
            card.setStrokeColor(strokeColor);
            card.setStrokeWidth((int) Math.max(1f, density));

            FrameLayout frame = new FrameLayout(this);
            frame.setLayoutParams(new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
            ));

            ImageView iv = new ImageView(this);
            iv.setLayoutParams(new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
            ));
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setImageBitmap(thumb);
            iv.setContentDescription(getString(R.string.photo_preview));
            final int viewIdx = i;
            iv.setOnClickListener(v -> showPhotoViewer(
                    getString(R.string.photo_preview),
                    new ArrayList<>(pendingAttachments),
                    viewIdx
            ));
            frame.addView(iv);

            ImageButton btnRemove = new ImageButton(this);
            FrameLayout.LayoutParams rmLp = new FrameLayout.LayoutParams(badgeSize, badgeSize);
            rmLp.gravity = Gravity.TOP | Gravity.END;
            rmLp.setMargins(badgeMargin, badgeMargin, badgeMargin, badgeMargin);
            btnRemove.setLayoutParams(rmLp);
            GradientDrawable badgeBg = new GradientDrawable();
            badgeBg.setShape(GradientDrawable.OVAL);
            badgeBg.setColor(Color.argb(200, 15, 23, 42));
            btnRemove.setBackground(badgeBg);
            btnRemove.setImageResource(R.drawable.ic_close_small);
            btnRemove.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            btnRemove.setPadding((int) (4 * density), (int) (4 * density), (int) (4 * density), (int) (4 * density));
            btnRemove.setContentDescription(getString(R.string.remove_photo));
            final int removeIdx = i;
            btnRemove.setOnClickListener(v -> removePendingAttachmentAt(removeIdx));
            frame.addView(btnRemove);

            card.addView(frame);
            activeAttachmentsStrip.addView(card);
        }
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
        Button btnToolPen = view.findViewById(R.id.btnToolPen);
        Button btnToolPencil = view.findViewById(R.id.btnToolPencil);
        Button btnToolFountain = view.findViewById(R.id.btnToolFountain);
        Button btnToolBrush = view.findViewById(R.id.btnToolBrush);
        Button btnPanMode = view.findViewById(R.id.btnPanMode);
        Button btnStylusOnly = view.findViewById(R.id.btnStylusOnly);
        Button btnUndo = view.findViewById(R.id.btnUndoStroke);
        Button btnClear = view.findViewById(R.id.btnClearCanvas);
        Button btnScrollUp = view.findViewById(R.id.btnScrollUp);
        Button btnScrollDown = view.findViewById(R.id.btnScrollDown);
        Button btnAddSpace = view.findViewById(R.id.btnAddSpace);

        Button[] toolButtons = new Button[]{btnToolPen, btnToolPencil, btnToolFountain, btnToolBrush};
        HandwritingView.ToolType[] toolTypes = new HandwritingView.ToolType[]{
                HandwritingView.ToolType.PEN,
                HandwritingView.ToolType.PENCIL,
                HandwritingView.ToolType.FOUNTAIN,
                HandwritingView.ToolType.BRUSH
        };
        int[] toolDescs = new int[]{
                R.string.tool_desc_pen,
                R.string.tool_desc_pencil,
                R.string.tool_desc_fountain,
                R.string.tool_desc_brush
        };
        final int[] activeToolIdx = new int[]{0};

        Runnable applyActiveTool = () -> {
            btnPanMode.setSelected(false);
            handwritingView.setPanMode(false);
            for (int i = 0; i < toolButtons.length; i++) {
                toolButtons[i].setSelected(i == activeToolIdx[0]);
            }
            handwritingView.setToolType(toolTypes[activeToolIdx[0]]);
            tvToolDesc.setText(toolDescs[activeToolIdx[0]]);
        };
        applyActiveTool.run();

        for (int i = 0; i < toolButtons.length; i++) {
            final int toolIdx = i;
            toolButtons[i].setOnClickListener(v -> {
                activeToolIdx[0] = toolIdx;
                applyActiveTool.run();
            });
        }

        btnPanMode.setOnClickListener(v -> {
            boolean nextPan = !handwritingView.isPanMode();
            handwritingView.setPanMode(nextPan);
            btnPanMode.setSelected(nextPan);
            if (nextPan) {
                for (Button b : toolButtons) {
                    b.setSelected(false);
                }
                tvToolDesc.setText(R.string.spen_pan_desc);
            } else {
                applyActiveTool.run();
            }
        });

        final boolean[] stylusOnlyState = new boolean[]{false};
        btnStylusOnly.setSelected(false);
        btnStylusOnly.setOnClickListener(v -> {
            stylusOnlyState[0] = !stylusOnlyState[0];
            btnStylusOnly.setSelected(stylusOnlyState[0]);
            handwritingView.setStylusOnly(stylusOnlyState[0]);
        });

        btnScrollUp.setOnClickListener(v -> handwritingView.smoothScrollByDp(-168f));
        btnScrollDown.setOnClickListener(v -> handwritingView.smoothScrollByDp(168f));
        btnAddSpace.setOnClickListener(v -> {
            if (handwritingView.expandPageByDp(360)) {
                Toast.makeText(this, R.string.spen_page_extended, Toast.LENGTH_SHORT).show();
                handwritingView.smoothScrollByDp(220f);
            } else {
                Toast.makeText(this, R.string.spen_page_max, Toast.LENGTH_SHORT).show();
            }
        });

        int[] swatchIds = new int[]{
                R.id.colorBlack, R.id.colorBlue, R.id.colorRed,
                R.id.colorGreen, R.id.colorOrange, R.id.colorPurple
        };
        int[] swatchColors = new int[]{
                Color.parseColor("#0F172A"),
                Color.parseColor("#3B5BDB"),
                Color.parseColor("#C81E1E"),
                Color.parseColor("#047857"),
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
                    swatchViews[i].setScaleX(1.12f);
                    swatchViews[i].setScaleY(1.12f);
                } else {
                    circle.setStroke((int) (1.5f * density), Color.WHITE);
                    swatchViews[i].setScaleX(1.0f);
                    swatchViews[i].setScaleY(1.0f);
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
                    appendPendingAttachment(savedPath, true);
                    dialog.dismiss();
                })
        );

        dialog.show();
    }

    private void showTaskDialog(@Nullable TaskItem taskToEdit) {
        final boolean isEditing = (taskToEdit != null);
        pendingAttachments.clear();
        sessionCreatedFiles.clear();
        sessionAddedHandwritten = false;

        final List<String> originalPhotos = new ArrayList<>();
        if (isEditing) {
            originalPhotos.addAll(taskToEdit.photoPaths);
            pendingAttachments.addAll(taskToEdit.photoPaths);
        }

        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_add_task, null);
        TextInputLayout tilTaskTitle = dialogView.findViewById(R.id.tilTaskTitle);
        TextInputEditText etTaskTitle = dialogView.findViewById(R.id.etTaskTitle);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            etTaskTitle.setAutoHandwritingEnabled(true);
        }

        Button btnQuickToday = dialogView.findViewById(R.id.btnQuickToday);
        Button btnQuickTomorrow = dialogView.findViewById(R.id.btnQuickTomorrow);
        Button btnQuickWeek = dialogView.findViewById(R.id.btnQuickWeek);
        Button btnPickDate = dialogView.findViewById(R.id.btnPickDate);
        TextView tvDateError = dialogView.findViewById(R.id.tvDateError);
        SwitchMaterial switchReminderCalendar = dialogView.findViewById(R.id.switchReminderCalendar);
        Button btnPickTime = dialogView.findViewById(R.id.btnPickTime);
        Button btnPickGallery = dialogView.findViewById(R.id.btnPickGallery);
        Button btnTakePhoto = dialogView.findViewById(R.id.btnTakePhoto);
        Button btnWriteSPen = dialogView.findViewById(R.id.btnWriteSPen);

        activeAttachmentsSection = dialogView.findViewById(R.id.attachmentsSection);
        activeAttachmentsCount = dialogView.findViewById(R.id.tvAttachmentsCount);
        activeAttachmentsStrip = dialogView.findViewById(R.id.attachmentsStrip);

        final Long[] selectedDueMillis = new Long[]{isEditing ? taskToEdit.dueDateMillis : null};
        final int[] selectedHour = new int[]{isEditing ? taskToEdit.reminderHour : 9};
        final int[] selectedMinute = new int[]{isEditing ? taskToEdit.reminderMinute : 0};
        final boolean[] savedSuccessfully = new boolean[]{false};

        if (isEditing) {
            etTaskTitle.setText(taskToEdit.title);
            if (etTaskTitle.getText() != null) {
                etTaskTitle.setSelection(etTaskTitle.getText().length());
            }
            switchReminderCalendar.setChecked(taskToEdit.reminderEnabled);
        } else {
            switchReminderCalendar.setChecked(true);
        }

        Runnable updateDateButton = () -> {
            if (selectedDueMillis[0] != null) {
                btnPickDate.setText("Plazo: " + displayDateFormat.format(new Date(selectedDueMillis[0])));
                tvDateError.setVisibility(View.GONE);
            } else {
                btnPickDate.setText(R.string.choose_date);
            }

            long todayMs = startOfDayOffset(0);
            long tomorrowMs = startOfDayOffset(1);
            long weekMs = startOfDayOffset(7);
            Long due = selectedDueMillis[0];
            btnQuickToday.setSelected(due != null && sameCalendarDay(due, todayMs));
            btnQuickTomorrow.setSelected(due != null && sameCalendarDay(due, tomorrowMs));
            btnQuickWeek.setSelected(due != null && sameCalendarDay(due, weekMs));
        };

        Runnable updateTimeButton = () -> {
            String timeStr = String.format(Locale.getDefault(), "%02d:%02d", selectedHour[0], selectedMinute[0]);
            btnPickTime.setText(getString(R.string.pick_time_prefix) + timeStr);
            btnPickTime.setVisibility(switchReminderCalendar.isChecked() ? View.VISIBLE : View.GONE);
        };

        updateDateButton.run();
        updateTimeButton.run();
        refreshActiveAttachmentsStrip();

        switchReminderCalendar.setOnCheckedChangeListener((buttonView, isChecked) -> {
            updateTimeButton.run();
            if (isChecked && !hasAllAlertPermissions()) {
                requestMissingAlertPermissions();
            }
        });

        btnPickTime.setOnClickListener(v -> new TimePickerDialog(
                this,
                (view, hourOfDay, minute) -> {
                    selectedHour[0] = hourOfDay;
                    selectedMinute[0] = minute;
                    updateTimeButton.run();
                },
                selectedHour[0],
                selectedMinute[0],
                true
        ).show());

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

        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(isEditing ? R.string.dialog_edit_title : R.string.dialog_title)
                .setView(dialogView)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.save, null)
                .create();

        dialog.setOnDismissListener(d -> {
            if (!savedSuccessfully[0]) {
                for (String created : sessionCreatedFiles) {
                    PhotoUtils.deletePhotoFile(created);
                }
            }
            pendingAttachments.clear();
            sessionCreatedFiles.clear();
            sessionAddedHandwritten = false;
            activeAttachmentsSection = null;
            activeAttachmentsCount = null;
            activeAttachmentsStrip = null;
        });

        dialog.setOnShowListener(d -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String title = etTaskTitle.getText() == null ? "" : etTaskTitle.getText().toString().trim();
                boolean valid = true;

                if (title.isEmpty()) {
                    if (!pendingAttachments.isEmpty()) {
                        title = getString(sessionAddedHandwritten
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

                boolean reminderOn = switchReminderCalendar.isChecked();
                TaskItem targetTask;

                if (isEditing) {
                    Set<String> kept = new HashSet<>(pendingAttachments);
                    for (String oldPath : originalPhotos) {
                        if (!kept.contains(oldPath)) {
                            PhotoUtils.deletePhotoFile(oldPath);
                        }
                    }
                    taskToEdit.title = title;
                    taskToEdit.dueDateMillis = selectedDueMillis[0];
                    taskToEdit.reminderHour = selectedHour[0];
                    taskToEdit.reminderMinute = selectedMinute[0];
                    taskToEdit.reminderEnabled = reminderOn;
                    taskToEdit.photoPaths.clear();
                    taskToEdit.photoPaths.addAll(pendingAttachments);
                    targetTask = taskToEdit;
                } else {
                    targetTask = new TaskItem(
                            UUID.randomUUID().toString(),
                            title,
                            selectedDueMillis[0],
                            System.currentTimeMillis(),
                            false,
                            new ArrayList<>(pendingAttachments),
                            selectedHour[0],
                            selectedMinute[0],
                            reminderOn,
                            -1L
                    );
                    allTasks.add(targetTask);
                }

                // Sync directly to Android Calendar + schedule audible APK alarms
                long eventId = CalendarSyncHelper.upsertTaskEvent(this, targetTask);
                targetTask.calendarEventId = eventId;
                ReminderScheduler.scheduleForTask(this, targetTask);

                savedSuccessfully[0] = true;
                storage.saveTasks(allTasks);
                refreshList();

                if (reminderOn && eventId > 0L) {
                    Toast.makeText(
                            this,
                            isEditing ? R.string.updated_with_calendar : R.string.saved_with_calendar,
                            Toast.LENGTH_SHORT
                    ).show();
                } else {
                    Toast.makeText(
                            this,
                            isEditing ? R.string.task_updated : R.string.task_saved,
                            Toast.LENGTH_SHORT
                    ).show();
                }
                if (reminderOn && !hasAllAlertPermissions()) {
                    requestMissingAlertPermissions();
                }
                dialog.dismiss();
            });
        });

        dialog.show();
    }

    @Override
    public void onToggleCompleted(TaskItem task, boolean completed) {
        task.completed = completed;
        if (completed) {
            ReminderScheduler.cancelForTask(this, task);
        } else {
            ReminderScheduler.scheduleForTask(this, task);
        }
        if (task.reminderEnabled) {
            task.calendarEventId = CalendarSyncHelper.upsertTaskEvent(this, task);
        }
        storage.saveTasks(allTasks);
        refreshList();
    }

    @Override
    public void onEditRequested(TaskItem task) {
        showTaskDialog(task);
    }

    @Override
    public void onPostponeOneDay(TaskItem task) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(task.dueDateMillis);
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        cal.add(Calendar.DAY_OF_YEAR, 1);
        task.dueDateMillis = cal.getTimeInMillis();

        long eventId = -1L;
        if (task.reminderEnabled && !task.completed) {
            eventId = CalendarSyncHelper.upsertTaskEvent(this, task);
            task.calendarEventId = eventId;
            ReminderScheduler.scheduleForTask(this, task);
        }

        storage.saveTasks(allTasks);
        refreshList();
        Toast.makeText(
                this,
                eventId > 0L ? R.string.task_postponed_calendar : R.string.task_postponed,
                Toast.LENGTH_SHORT
        ).show();
    }

    @Override
    public void onDeleteRequested(TaskItem task) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.delete_confirm_title)
                .setMessage(getString(R.string.delete_confirm_msg) + "\n\n\"" + task.title + "\"")
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.delete, (dialog, which) -> {
                    ReminderScheduler.cancelForTask(this, task);
                    CalendarSyncHelper.deleteTaskEvent(this, task.calendarEventId);
                    for (String photoPath : task.photoPaths) {
                        PhotoUtils.deletePhotoFile(photoPath);
                    }
                    allTasks.remove(task);
                    storage.saveTasks(allTasks);
                    refreshList();
                    Toast.makeText(this, R.string.task_deleted, Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    @Override
    public void onPhotoClicked(TaskItem task, int photoIndex) {
        showPhotoViewer(task.title, task.photoPaths, photoIndex);
    }

    private void showPhotoViewer(String title, List<String> paths, int startIndex) {
        if (paths == null || paths.isEmpty()) {
            return;
        }
        final int[] currentIdx = new int[]{Math.max(0, Math.min(startIndex, paths.size() - 1))};

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (12 * getResources().getDisplayMetrics().density);
        container.setPadding(pad, pad, pad, pad);

        TextView tvCounter = new TextView(this);
        tvCounter.setGravity(Gravity.CENTER);
        tvCounter.setPadding(0, 0, 0, (int) (8 * getResources().getDisplayMetrics().density));
        tvCounter.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        tvCounter.setTextSize(13f);
        if (paths.size() > 1) {
            container.addView(tvCounter);
        }

        ScrollView photoScroll = new ScrollView(this);
        photoScroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        photoScroll.setVerticalScrollBarEnabled(true);

        ImageView fullView = new ImageView(this);
        fullView.setAdjustViewBounds(true);
        fullView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        fullView.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        photoScroll.addView(fullView);
        container.addView(photoScroll);

        Runnable renderPhoto = () -> {
            Bitmap bmp = PhotoUtils.loadBitmapFromPath(paths.get(currentIdx[0]), 2048);
            if (bmp != null) {
                fullView.setImageBitmap(bmp);
                photoScroll.scrollTo(0, 0);
            }
            if (paths.size() > 1) {
                tvCounter.setText((currentIdx[0] + 1) + " / " + paths.size());
            }
        };
        renderPhoto.run();

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this)
                .setTitle(title)
                .setView(container)
                .setPositiveButton(R.string.close, null);

        if (paths.size() > 1) {
            builder.setNeutralButton(R.string.prev_photo, null);
            builder.setNegativeButton(R.string.next_photo, null);
        }

        AlertDialog dialog = builder.create();
        if (paths.size() > 1) {
            dialog.setOnShowListener(d -> {
                dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                    currentIdx[0] = (currentIdx[0] - 1 + paths.size()) % paths.size();
                    renderPhoto.run();
                });
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v -> {
                    currentIdx[0] = (currentIdx[0] + 1) % paths.size();
                    renderPhoto.run();
                });
            });
        }
        dialog.show();
    }

    private void refreshList() {
        List<TaskItem> filtered = new ArrayList<>();
        int pendingCount = 0;
        int doneCount = 0;
        String queryLower = searchQuery.toLowerCase(Locale.getDefault());

        for (TaskItem task : allTasks) {
            if (task.completed) {
                doneCount++;
            } else {
                pendingCount++;
            }

            boolean matchesFilter = (currentFilter == FilterMode.ALL)
                    || (currentFilter == FilterMode.PENDING && !task.completed)
                    || (currentFilter == FilterMode.DONE && task.completed);

            boolean matchesQuery = queryLower.isEmpty()
                    || (task.title != null && task.title.toLowerCase(Locale.getDefault()).contains(queryLower));

            if (matchesFilter && matchesQuery) {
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

        int totalCount = allTasks.size();
        btnFilterAll.setText(getString(R.string.filter_all) + " (" + totalCount + ")");
        btnFilterPending.setText(getString(R.string.filter_pending) + " (" + pendingCount + ")");
        btnFilterDone.setText(getString(R.string.filter_done) + " (" + doneCount + ")");

        btnFilterAll.setSelected(currentFilter == FilterMode.ALL);
        btnFilterPending.setSelected(currentFilter == FilterMode.PENDING);
        btnFilterDone.setSelected(currentFilter == FilterMode.DONE);

        if (totalCount == 0) {
            tvSummary.setText(R.string.subtitle_empty);
            layoutProgress.setVisibility(View.GONE);
        } else {
            tvSummary.setText(pendingCount + " pendiente(s) · " + doneCount + " hecha(s)");
            int percent = Math.round((doneCount * 100f) / totalCount);
            progressTasks.setProgress(percent);
            tvProgressPercent.setText(percent + "%");
            layoutProgress.setVisibility(View.VISIBLE);
        }

        boolean isEmpty = filtered.isEmpty();
        emptyState.setVisibility(isEmpty ? View.VISIBLE : View.GONE);
        recyclerTasks.setVisibility(isEmpty ? View.GONE : View.VISIBLE);

        if (isEmpty) {
            if (!queryLower.isEmpty()) {
                tvEmptyTitle.setText(R.string.empty_search_title);
                tvEmptyDesc.setText(R.string.empty_search_desc);
            } else if (totalCount == 0) {
                tvEmptyTitle.setText(R.string.empty_title);
                tvEmptyDesc.setText(R.string.empty_desc);
            } else if (currentFilter == FilterMode.PENDING) {
                tvEmptyTitle.setText(R.string.empty_pending_title);
                tvEmptyDesc.setText(R.string.empty_pending_desc);
            } else if (currentFilter == FilterMode.DONE) {
                tvEmptyTitle.setText(R.string.empty_done_title);
                tvEmptyDesc.setText(R.string.empty_done_desc);
            } else {
                tvEmptyTitle.setText(R.string.empty_title);
                tvEmptyDesc.setText(R.string.empty_desc);
            }
        }
    }

    private static boolean sameCalendarDay(long millisA, long millisB) {
        Calendar a = Calendar.getInstance();
        a.setTimeInMillis(millisA);
        Calendar b = Calendar.getInstance();
        b.setTimeInMillis(millisB);
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR)
                && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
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
