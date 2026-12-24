package io.asherman.enlight.control;

import android.graphics.Color;
import android.view.View;
import android.widget.TextView;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;

import net.vector57.android.mrpc.AndroidMRPC;
import net.vector57.android.mrpc.MRPCActivity;
import net.vector57.mrpc.MRPC;

import java.util.Locale;

import io.asherman.enlight.R;
import io.asherman.enlight.control.drawable.ColorSeekBar;

public class ColorViewHolder extends ControlListAdapter.ControlViewHolder {
    private final ColorSeekBar seekBar;
    private final TextView valueLabel;

    ColorViewHolder(View v) {
        super(v);
        seekBar = (ColorSeekBar) v.findViewById(R.id.colorSlider);
        valueLabel = (TextView) v.findViewById(R.id.group_value);
    }

    private void updateColorLabel(int color) {
        if (valueLabel == null) {
            return;
        }
        String hex = String.format(Locale.US, "#%06X", color & 0xFFFFFF);
        valueLabel.setText(hex);
        valueLabel.setTextColor(color);
    }

    @Override
    public void setReorderMode(boolean enabled) {
        super.setReorderMode(enabled);
        seekBar.setEnabled(!enabled);
    }

    @Override
    protected void setControlItemValue(JsonElement value) {
        super.setControlItemValue(value);
        if (value != null && value.isJsonArray()) {
            JsonArray arr = value.getAsJsonArray();
            if (arr.size() >= 3) {
                try {
                    int r = Math.round(Math.max(0f, Math.min(1f, arr.get(0).getAsFloat())) * 255f);
                    int g = Math.round(Math.max(0f, Math.min(1f, arr.get(1).getAsFloat())) * 255f);
                    int b = Math.round(Math.max(0f, Math.min(1f, arr.get(2).getAsFloat())) * 255f);
                    int color = Color.rgb(r, g, b);
                    seekBar.setColorQuiet(color);
                    updateColorLabel(color);
                    return;
                } catch (Exception ignored) { }
            }
        }
        updateColorLabel(seekBar.getColor());
    }

    @Override
    protected void bindItem(final ControlItem item) {
        super.bindItem(item);
        seekBar.setOnColorChangeListener((pos, color, finalCommit) -> {
            updateColorLabel(color);
            float r = ((color >> 16) & 0xFF) / 255.0f;
            float g = ((color >> 8) & 0xFF) / 255.0f;
            float b = (color & 0xFF) / 255.0f;
            float[] rgb = new float[]{r, g, b};
            if (finalCommit) {
                AndroidMRPC mrpc = MRPCActivity.mrpc();
                if (mrpc != null) {
                    mrpc.RPC(item.path, rgb, null, true);
                }
                ControlStateStore.recordWrite(itemView.getContext(), item.path, MRPC.gson().toJsonTree(rgb));
            } else {
                MRPCActivity.mrpc(item.path, rgb, null, false);
            }
        });
    }
}
