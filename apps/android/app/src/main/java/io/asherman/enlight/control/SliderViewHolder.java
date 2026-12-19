package io.asherman.enlight.control;

import android.view.View;
import android.widget.SeekBar;

import net.vector57.android.mrpc.AndroidMRPC;
import net.vector57.android.mrpc.MRPCActivity;
import io.asherman.enlight.R;
import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

import net.vector57.mrpc.MRPC;

/**
 * Created by Alex Sherman on 1/26/2017.
 */


public class SliderViewHolder extends ControlListAdapter.ControlViewHolder {
    public SeekBar group_seek;
    public SliderViewHolder(View v) {
        super(v);
        group_seek = (SeekBar)v.findViewById(R.id.group_seek);
        group_seek.setMax(100);
    }

    private void attachListener() {
        group_seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int i, boolean b) {
                MRPCActivity.mrpc(item.path, i / 100.0f, null, false);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {

            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                float value = seekBar.getProgress() / 100.0f;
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
            progress = (int) (value.getAsFloat() * 100);
        }
        group_seek.setOnSeekBarChangeListener(null);
        group_seek.setProgress(progress);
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
