package io.asherman.enlight.control;

import android.view.View;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

import net.vector57.android.mrpc.MRPCActivity;
import net.vector57.mrpc.MRPC;

import io.asherman.enlight.R;
import io.asherman.enlight.control.drawable.EToggleButton;

public class ToggleViewHolder extends ControlListAdapter.ControlViewHolder {
    public EToggleButton group_toggle;

    public ToggleViewHolder(View v) {
        super(v);
        group_toggle = (EToggleButton) v.findViewById(R.id.group_toggle);
    }

    private static boolean isLockPath(String path) {
        return path != null && path.endsWith(".lock");
    }

    @Override
    protected void bindItem(final ControlItem item) {
        group_toggle.setLockMode(isLockPath(item.path));
        group_toggle.setText(item.name);
        super.bindItem(item);
        attachListener();
    }

    private void attachListener() {
        group_toggle.setOnCheckedChangeListener((buttonView, isChecked) -> {
            MRPCActivity.mrpc(item.path, isChecked);
            ControlStateStore.recordWrite(itemView.getContext(), item.path, new JsonPrimitive(isChecked));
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
            } catch (Exception ignored) { }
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
        attachListener();
    }
}
