package com.luisp193.cosaspendientes;

import android.graphics.Bitmap;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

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
        void onDeleteRequested(TaskItem task);
        void onPhotoClicked(TaskItem task);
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
        private final TextView tvTitle;
        private final TextView tvDeadlineBadge;
        private final TextView tvStatusHint;
        private final TextView tvCreatedDate;
        private final View cardTaskPhoto;
        private final ImageView ivTaskPhoto;
        private final ImageButton btnDelete;

        TaskViewHolder(@NonNull View itemView) {
            super(itemView);
            cbDone = itemView.findViewById(R.id.cbDone);
            tvTitle = itemView.findViewById(R.id.tvTitle);
            tvDeadlineBadge = itemView.findViewById(R.id.tvDeadlineBadge);
            tvStatusHint = itemView.findViewById(R.id.tvStatusHint);
            tvCreatedDate = itemView.findViewById(R.id.tvCreatedDate);
            cardTaskPhoto = itemView.findViewById(R.id.cardTaskPhoto);
            ivTaskPhoto = itemView.findViewById(R.id.ivTaskPhoto);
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

            if (task.hasPhoto()) {
                Bitmap thumb = PhotoUtils.loadBitmapFromPath(task.photoPath, 360);
                if (thumb != null) {
                    ivTaskPhoto.setImageBitmap(thumb);
                    cardTaskPhoto.setVisibility(View.VISIBLE);
                    cardTaskPhoto.setOnClickListener(v -> listener.onPhotoClicked(task));
                } else {
                    cardTaskPhoto.setVisibility(View.GONE);
                    cardTaskPhoto.setOnClickListener(null);
                }
            } else {
                ivTaskPhoto.setImageDrawable(null);
                cardTaskPhoto.setVisibility(View.GONE);
                cardTaskPhoto.setOnClickListener(null);
            }

            applyStatusStyle(task);

            cbDone.setOnCheckedChangeListener((buttonView, isChecked) -> listener.onToggleCompleted(task, isChecked));
            btnDelete.setOnClickListener(v -> listener.onDeleteRequested(task));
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
