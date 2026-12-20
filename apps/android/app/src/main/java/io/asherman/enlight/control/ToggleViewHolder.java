package io.asherman.enlight.control;

import android.view.View;
import android.widget.CompoundButton;
import android.widget.ToggleButton;

import net.vector57.android.mrpc.MRPCActivity;
import io.asherman.enlight.R;
import io.asherman.enlight.control.drawable.EToggleButton;
import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

import net.vector57.mrpc.MRPC;
import net.vector57.mrpc.Message;
import net.vector57.mrpc.Result;

/**
 * Created by Alex Sherman on 1/26/2017.
 */


public class ToggleViewHolder extends ControlListAdapter.ControlViewHolder {
    // each data item is just a string in this case
    public EToggleButton group_toggle;
    public ToggleViewHolder(View v) {
        super(v);
        group_toggle = (EToggleButton)v.findViewById(R.id.group_toggle);
    }

    private static boolean isLockPath(String path) {
        return path != null && path.endsWith(".lock");
    }

    private void updateSubtitle(boolean checked) {
        if (item != null && isLockPath(item.path)) {
            group_toggle.setSubtitle(checked ? "Locked" : "Unlocked");
        } else {
            group_toggle.setSubtitle(null);
        }
    }

    @Override
    protected void bindItem(final ControlItem item) {
        super.bindItem(item);
        attachListener();
        group_toggle.setText(item.name);
        updateSubtitle(group_toggle.isChecked());
    }

    private void attachListener() {
        group_toggle.setOnCheckedChangeListener(new EToggleButton.CheckChangeListener() {
            @Override
            public void onCheckedChanged(EToggleButton buttonView, boolean isChecked) {
                updateSubtitle(isChecked);
                MRPCActivity.mrpc(item.path, isChecked);
                ControlStateStore.recordWrite(itemView.getContext(), item.path, new JsonPrimitive(isChecked));
            }
        });
    }

    @Override
    public void queryControlState() {
        super.queryControlState();
    }

    @Override
    public void setControlItemValue(final JsonElement value) {
        super.setControlItemValue(value);
        boolean checked = false;
        if (value != null && !value.isJsonNull()) {
            try {
                Boolean parsed = MRPC.gson().fromJson(value, Boolean.class);
                if (parsed != null) {
                    checked = parsed;
                }
            } catch (Exception e) { }
        }
        setControlItemValue(checked);
    }

    @Override
    public void setReorderMode(boolean enabled) {
        super.setReorderMode(enabled);
        group_toggle.setEnabled(!enabled);
        group_toggle.setClickable(!enabled);
    }

    private void setControlItemValue(boolean value) {
        group_toggle.setOnCheckedChangeListener(null);
        group_toggle.setChecked(value);
        updateSubtitle(value);
        attachListener();
    }
}
