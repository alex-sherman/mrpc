package io.asherman.enlight.control;

import androidx.recyclerview.widget.RecyclerView;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import io.asherman.enlight.R;
import com.google.gson.JsonElement;

import net.vector57.android.mrpc.MRPCActivity;
import net.vector57.mrpc.Result;

import java.util.List;

public class ControlListAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    private final List<ControlItem> controlItems;
    private boolean reorderMode = false;

    public ControlListAdapter(List<ControlItem> control_items) {
        this.controlItems = control_items;
    }

    public void setReorderMode(boolean enabled) {
        if (this.reorderMode != enabled) {
            this.reorderMode = enabled;
            notifyDataSetChanged();
        }
    }

    public boolean isReorderMode() {
        return reorderMode;
    }

    @Override
    public int getItemCount() {
        return controlItems.size();
    }

    public ControlItem getItem(int position) {
        if (position < 0 || position >= controlItems.size()) {
            return null;
        }
        return controlItems.get(position);
    }

    @Override
    public int getItemViewType(int position) {
        switch (controlItems.get(position).type) {
            case toggle:
                return R.layout.view_toggle_item;
            case slider:
                return R.layout.view_slider_item;
            case button:
                return R.layout.view_button_item;
            case color:
                return R.layout.view_color_item;
            case thermostat:
                return R.layout.view_thermostat_item;
        }
        return controlItems.get(position).type.ordinal();
    }

    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(viewType, parent, false);
        if (viewType == R.layout.view_toggle_item) {
            return new ToggleViewHolder(v);
        } else if (viewType == R.layout.view_slider_item) {
            return new SliderViewHolder(v);
        } else if (viewType == R.layout.view_button_item) {
            return new ButtonViewHolder(v);
        } else if (viewType == R.layout.view_color_item) {
            return new ColorViewHolder(v);
        } else if (viewType == R.layout.view_thermostat_item) {
            return new ThermostatViewHolder(v);
        } else {
            throw new IllegalStateException("Unknown type in onCreateViewHolder");
        }
    }

    @Override
    public void onBindViewHolder(RecyclerView.ViewHolder holder, final int position) {
        ControlViewHolder cvh = (ControlViewHolder) holder;
        cvh.bindItem(controlItems.get(position));
        cvh.setReorderMode(reorderMode);
    }

    public static class ControlViewHolder extends RecyclerView.ViewHolder {

        TextView label;
        ControlItem item;
        ControlViewHolder(View v) {
            super(v);
            label = (TextView)v.findViewById(R.id.group_label);
        }

        public void setReorderMode(boolean enabled) {
            float scale = enabled ? 0.94f : 1.0f;
            itemView.setScaleX(scale);
            itemView.setScaleY(scale);
            itemView.setAlpha(1.0f);
        }

        protected void bindItem(ControlItem item) {
            if (label != null) {
                label.setText(item.name);
            }
            this.item = item;
            JsonElement cached = ControlStateStore.getState(item.path);
            setControlItemValue(cached != null ? cached : item.state);
        }

        protected void setControlItemValue(JsonElement value) {
            item.state = value;
        }

        public void queryControlState() {
            final String path = item.path;
            final boolean isToggle = item.type == ControlItem.ControlType.toggle;
            final boolean[] receivedFirst = {false};
            MRPCActivity.mrpc(path, null, new Result.Callback() {
                @Override
                public void onSuccess(JsonElement value) {
                    boolean mergeOr = isToggle && receivedFirst[0];
                    receivedFirst[0] = true;
                    JsonElement updated = ControlStateStore.recordQueryResult(
                            itemView.getContext(), path, value, mergeOr);
                    setControlItemValue(updated != null ? updated : value);
                }
            });
        }
    }

}