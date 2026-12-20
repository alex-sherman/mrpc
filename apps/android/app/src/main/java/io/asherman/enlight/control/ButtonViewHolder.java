package io.asherman.enlight.control;

import android.view.View;
import android.widget.Button;

import net.vector57.android.mrpc.MRPCActivity;
import io.asherman.enlight.R;
import io.asherman.enlight.control.drawable.EButton;

/**
 * Created by Alex Sherman on 1/26/2017.
 */


public class ButtonViewHolder extends ControlListAdapter.ControlViewHolder {
    public EButton group_button;
    public ButtonViewHolder(View v) {
        super(v);
        group_button = (EButton)v.findViewById(R.id.group_toggle);
    }
    @Override
    public void bindItem(final ControlItem item) {
        super.bindItem(item);
        if(item.argument != null) {
            if (item.path != null && item.path.endsWith(".lock")
                    && item.argument.isJsonPrimitive()
                    && item.argument.getAsJsonPrimitive().isBoolean()) {
                group_button.setText(item.argument.getAsBoolean() ? "Locked" : "Unlocked");
            } else {
                String argString = item.argument.getAsString();
                if(argString != null) {
                    argString = argString.replace('_', ' ');
                    group_button.setText(argString);
                }
            }
        }
        group_button.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                MRPCActivity.mrpc(item.path, item.argument);
            }
        });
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
