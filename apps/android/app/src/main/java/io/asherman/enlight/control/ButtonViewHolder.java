package io.asherman.enlight.control;

import android.view.View;

import net.vector57.android.mrpc.MRPCActivity;

import java.util.Locale;

import io.asherman.enlight.R;
import io.asherman.enlight.control.drawable.EButton;

public class ButtonViewHolder extends ControlListAdapter.ControlViewHolder {
    public EButton group_button;

    public ButtonViewHolder(View v) {
        super(v);
        group_button = (EButton) v.findViewById(R.id.group_toggle);
    }

    private static String formatMethodLabel(String path) {
        if (path != null) {
            int dot = path.lastIndexOf('.');
            if (dot >= 0 && dot + 1 < path.length()) {
                String method = path.substring(dot + 1).replace('_', ' ').trim();
                if (!method.isEmpty()) {
                    return method.substring(0, 1).toUpperCase(Locale.US) + method.substring(1);
                }
            }
        }
        return "Action";
    }

    @Override
    public void bindItem(final ControlItem item) {
        super.bindItem(item);
        group_button.setText(item.name);
        group_button.setSubtitle(formatMethodLabel(item.path));
        group_button.setOnClickListener(view -> MRPCActivity.mrpc(item.path, item.argument));
    }

    @Override
    public void setReorderMode(boolean enabled) {
        super.setReorderMode(enabled);
        group_button.setEnabled(!enabled);
        group_button.setClickable(!enabled);
    }

    // Buttons don't have state
    @Override
    public void queryControlState() { }
}
