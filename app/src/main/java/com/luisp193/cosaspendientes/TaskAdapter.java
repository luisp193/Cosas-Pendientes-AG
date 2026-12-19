package com.luisp193.cosaspendientes;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.card.MaterialCardView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

public class TaskAdapter extends RecyclerView.Adapter<TaskAdapter.TaskViewHolder> {

    public interface OnTaskActionListener {
        void onToggleCompleted(TaskItem task, boolean completed);
        void onEditRequested(TaskItem task);
        void onDeleteRequested(TaskItem task);
        void onPhotoClicked(TaskItem task, int photoIndex);
    }

    private final List<TaskItem> items = new ArrayList<>();
    private final OnTaskActionListener listener;
    private final SimpleDateFormat deadlineFormat = new SimpleDateFormat("dd/MM/yyyy", new Locale("es", "ES"));
    private final SimpleDateFormat createdFormat = new SimpleDateFormat("dd/MM/yyyy HH:mm", new Locale("es", "ES"));

    public TaskAdapter(OnTaskActionListener listener) {
        this.listener = listener;
    }

    public void submitList(List<TaskItem> newItems) {
        items.clear();
        items.addAll(newItems);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public TaskViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_task, parent, false);
        return new TaskViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull TaskViewHolder holder, int position) {
        TaskItem task = items.get(position);
        holder.bind(task);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    class TaskViewHolder extends RecyclerView.ViewHolder {
        private final CheckBox cbDone;
        private final View taskContentArea;
        private final TextView tvTitle;
        private final TextView tvDeadlineBadge;
        private final TextView tvStatusHint;
        private final TextView tvCreatedDate;
        private final TextView tvReminderInfo;
        private final View scrollTaskPhotos;
        private final LinearLayout layoutTaskPhotos;
        private final ImageButton btnEdit;
        private final ImageButton btnDelete;

        TaskViewHolder(@NonNull View itemView) {
            super(itemView);
            cbDone = itemView.findViewById(R.id.cbDone);
            taskContentArea = itemView.findViewById(R.id.taskContentArea);
            tvTitle = itemView.findViewById(R.id.tvTitle);
            tvDeadlineBadge = itemView.findViewById(R.id.tvDeadlineBadge);
            tvStatusHint = itemView.findViewById(R.id.tvStatusHint);
            tvCreatedDate = itemView.findViewById(R.id.tvCreatedDate);
            tvReminderInfo = itemView.findViewById(R.id.tvReminderInfo);
            scrollTaskPhotos = itemView.findViewById(R.id.scrollTaskPhotos);
            layoutTaskPhotos = itemView.findViewById(R.id.layoutTaskPhotos);
            btnEdit = itemView.findViewById(R.id.btnEdit);
            btnDelete = itemView.findViewById(R.id.btnDelete);
        }

        void bind(TaskItem task) {
            cbDone.setOnCheckedChangeListener(null);
            cbDone.setChecked(task.completed);
            tvTitle.setText(task.title);

            if (task.completed) {
                tvTitle.setPaintFlags(tvTitle.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
                tvTitle.setAlpha(0.55f);
            } else {
                tvTitle.setPaintFlags(tvTitle.getPaintFlags() & (~Paint.STRIKE_THRU_TEXT_FLAG));
                tvTitle.setAlpha(1.0f);
            }

            tvDeadlineBadge.setText("Plazo: " + deadlineFormat.format(new Date(task.dueDateMillis)));
            tvCreatedDate.setText("Guardada el " + createdFormat.format(new Date(task.createdAtMillis)));

            if (!task.completed && task.reminderEnabled) {
                String timeStr = String.format(Locale.getDefault(), "%02d:%02d", task.reminderHour, task.reminderMinute);
                String info = "🔔 Aviso 1 día antes y el plazo (" + timeStr + ")";
                if (task.isInCalendar()) {
                    info += " · 📅 En calendario";
                }
                tvReminderInfo.setText(info);
                tvReminderInfo.setVisibility(View.VISIBLE);
            } else {
                tvReminderInfo.setVisibility(View.GONE);
            }

            bindThumbnails(task);
            applyStatusStyle(task);

            taskContentArea.setOnClickListener(v -> listener.onEditRequested(task));
            btnEdit.setOnClickListener(v -> listener.onEditRequested(task));
            cbDone.setOnCheckedChangeListener((buttonView, isChecked) -> listener.onToggleCompleted(task, isChecked));
            btnDelete.setOnClickListener(v -> listener.onDeleteRequested(task));
        }

        private void bindThumbnails(TaskItem task) {
            layoutTaskPhotos.removeAllViews();
            if (!task.hasPhotos()) {
                scrollTaskPhotos.setVisibility(View.GONE);
                return;
            }

            Context ctx = itemView.getContext();
            int thumbW = (int) dpToPx(96);
            int thumbH = (int) dpToPx(74);
            int marginEnd = (int) dpToPx(8);
            int radius = (int) dpToPx(10);
            int strokeColor = ContextCompat.getColor(ctx, R.color.divider);

            int visibleCount = 0;
            for (int i = 0; i < task.photoPaths.size(); i++) {
                String path = task.photoPaths.get(i);
                Bitmap thumb = PhotoUtils.loadBitmapFromPath(path, 320);
                if (thumb == null) {
                    continue;
                }

                MaterialCardView card = new MaterialCardView(ctx);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(thumbW, thumbH);
                lp.setMarginEnd(marginEnd);
                card.setLayoutParams(lp);
                card.setRadius(radius);
                card.setCardElevation(0f);
                card.setStrokeColor(strokeColor);
                card.setStrokeWidth((int) Math.max(1f, dpToPx(1)));

                ImageView iv = new ImageView(ctx);
                iv.setLayoutParams(new ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                ));
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setImageBitmap(thumb);
                iv.setContentDescription(ctx.getString(R.string.photo_preview));
                card.addView(iv);

                final int photoIndex = i;
                card.setOnClickListener(v -> listener.onPhotoClicked(task, photoIndex));
                layoutTaskPhotos.addView(card);
                visibleCount++;
            }

            scrollTaskPhotos.setVisibility(visibleCount > 0 ? View.VISIBLE : View.GONE);
        }

        private void applyStatusStyle(TaskItem task) {
            int bgColorRes;
            int fgColorRes;
            String statusText;

            if (task.completed) {
                bgColorRes = R.color.status_ok_bg;
                fgColorRes = R.color.status_ok;
                statusText = "Completada";
            } else {
                long daysDiff = daysFromToday(task.dueDateMillis);
                if (daysDiff < 0) {
                    bgColorRes = R.color.status_overdue_bg;
                    fgColorRes = R.color.status_overdue;
                    long overdue = Math.abs(daysDiff);
                    statusText = overdue == 1 ? "Vencida ayer" : "Vencida hace " + overdue + " días";
                } else if (daysDiff == 0) {
                    bgColorRes = R.color.status_soon_bg;
                    fgColorRes = R.color.status_soon;
                    statusText = "Vence hoy";
                } else if (daysDiff == 1) {
                    bgColorRes = R.color.status_soon_bg;
                    fgColorRes = R.color.status_soon;
                    statusText = "Vence mañana";
                } else {
                    bgColorRes = R.color.primary_container;
                    fgColorRes = R.color.primary_dark;
                    statusText = "En " + daysDiff + " días";
                }
            }

            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dpToPx(12));
            bg.setColor(ContextCompat.getColor(itemView.getContext(), bgColorRes));
            tvDeadlineBadge.setBackground(bg);
            tvDeadlineBadge.setTextColor(ContextCompat.getColor(itemView.getContext(), fgColorRes));

            tvStatusHint.setText(statusText);
            tvStatusHint.setTextColor(ContextCompat.getColor(itemView.getContext(), fgColorRes));
        }

        private float dpToPx(int dp) {
            return dp * itemView.getResources().getDisplayMetrics().density;
        }
    }

    private static long daysFromToday(long targetMillis) {
        Calendar today = Calendar.getInstance();
        today.set(Calendar.HOUR_OF_DAY, 0);
        today.set(Calendar.MINUTE, 0);
        today.set(Calendar.SECOND, 0);
        today.set(Calendar.MILLISECOND, 0);

        Calendar target = Calendar.getInstance();
        target.setTimeInMillis(targetMillis);
        target.set(Calendar.HOUR_OF_DAY, 0);
        target.set(Calendar.MINUTE, 0);
        target.set(Calendar.SECOND, 0);
        target.set(Calendar.MILLISECOND, 0);

        long diffMillis = target.getTimeInMillis() - today.getTimeInMillis();
        return TimeUnit.MILLISECONDS.toDays(diffMillis);
    }
}
