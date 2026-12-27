package io.asherman.enlight.control;

import android.os.SystemClock;
import android.view.View;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

import net.vector57.android.mrpc.AndroidMRPC;
import net.vector57.android.mrpc.MRPCActivity;

import io.asherman.enlight.R;
import io.asherman.enlight.control.drawable.DimmerSeekBar;

public class SliderViewHolder extends ControlListAdapter.ControlViewHolder {
    private static final long DRAG_SEND_INTERVAL_MS = 150L;

    public DimmerSeekBar group_seek;
    private final TextView valueLabel;
    private final int warmColor;
    private final int offColor;
    private long lastSendMs;

    public SliderViewHolder(View v) {
        super(v);
        group_seek = (DimmerSeekBar) v.findViewById(R.id.group_seek);
        valueLabel = (TextView) v.findViewById(R.id.group_value);
        warmColor = ContextCompat.getColor(v.getContext(), R.color.filament_warm);
        offColor = ContextCompat.getColor(v.getContext(), R.color.text_state_off);
        group_seek.setMax(100);
    }

    private void updateValueLabel(int progress) {
        if (valueLabel == null) {
            return;
        }
        valueLabel.setText(progress + "%");
        valueLabel.setTextColor(progress > 0 ? warmColor : offColor);
    }

    private void attachListener() {
        group_seek.setOnProgressChangeListener(new DimmerSeekBar.OnProgressChangeListener() {
            @Override
            public void onProgressChanged(DimmerSeekBar seekBar, int progress, boolean fromUser) {
                updateValueLabel(progress);
                if (fromUser) {
                    long now = SystemClock.elapsedRealtime();
                    if (now - lastSendMs >= DRAG_SEND_INTERVAL_MS) {
                        lastSendMs = now;
                        MRPCActivity.mrpc(item.path, progress / 100.0f, null, false);
                    }
                }
            }

            @Override
            public void onStopTrackingTouch(DimmerSeekBar seekBar, int progress) {
                lastSendMs = SystemClock.elapsedRealtime();
                float value = progress / 100.0f;
                AndroidMRPC mrpc = MRPCActivity.mrpc();
                if (mrpc != null) {
                    mrpc.RPC(item.path, value, null, true);
                }
                ControlStateStore.recordWrite(itemView.getContext(), item.path, new JsonPrimitive(value));
            }
        });
    }

    @Override
    protected void setControlItemValue(JsonElement value) {
        super.setControlItemValue(value);
        int progress = 0;
        if (value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()) {
            progress = Math.round(Math.max(0f, Math.min(1f, value.getAsFloat())) * 100f);
        }
        group_seek.setOnProgressChangeListener(null);
        group_seek.setProgress(progress);
        updateValueLabel(progress);
        attachListener();
    }

    @Override
    public void setReorderMode(boolean enabled) {
        super.setReorderMode(enabled);
        group_seek.setEnabled(!enabled);
    }

    @Override
    public void bindItem(final ControlItem item) {
        super.bindItem(item);
        attachListener();
    }
}
