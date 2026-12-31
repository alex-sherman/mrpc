package io.asherman.enlight;

import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.net.Uri;
import android.os.Bundle;
import androidx.annotation.NonNull;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.core.content.ContextCompat;
import com.google.android.material.snackbar.Snackbar;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.ItemTouchHelper;
import android.view.HapticFeedbackConstants;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.Toast;

import io.asherman.enlight.browser.DeviceBrowserActivity;
import io.asherman.enlight.control.ControlItem;
import io.asherman.enlight.control.ControlListAdapter;
import io.asherman.enlight.control.ControlStateStore;
import io.asherman.enlight.control.ControlSwitchDAO;
import io.asherman.enlight.dialog.AddControlDialog;
import io.asherman.enlight.dialog.ImportControlDialog;
import io.asherman.enlight.util.MRPCResponses;
import io.asherman.enlight.wear.WearSyncManager;
import com.google.zxing.integration.android.IntentIntegrator;
import com.google.zxing.integration.android.IntentResult;

import net.vector57.android.mrpc.AndroidMRPC;
import net.vector57.android.mrpc.MRPCActivity;

public class MainActivity extends MRPCActivity {

    private static final String TAG = "MainActivity";

    private CoordinatorLayout rootView;
    private RecyclerView recyclerView;
    private ControlListAdapter adapter;
    private ItemTouchHelper reorderHelper;
    private boolean isReorderMode = false;
    private MenuItem menuItemConfirm;
    private MenuItem menuItemAdd;
    private MenuItem menuItemRefresh;
    private static MainActivity single;

    public static void notifyDataSetChanged() {
        final MainActivity act = single;
        if (act != null && act.recyclerView != null && act.recyclerView.getAdapter() != null) {
            act.runOnUiThread(() -> {
                if (act.recyclerView != null && act.recyclerView.getAdapter() != null) {
                    act.recyclerView.getAdapter().notifyDataSetChanged();
                }
            });
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        single = this;
        createReorderHelper();
        setContentView(R.layout.activity_main);

        rootView = (CoordinatorLayout) findViewById(R.id.activity_main);
        recyclerView = (RecyclerView) findViewById(R.id.enlight_controls_list);
        recyclerView.setHasFixedSize(true);

        adapter = new ControlListAdapter(ControlSwitchDAO.getControls(this));
        GridLayoutManager layoutManager = new GridLayoutManager(this, 2);
        layoutManager.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override
            public int getSpanSize(int position) {
                ControlItem item = adapter.getItem(position);
                if (item != null && (item.type == ControlItem.ControlType.slider
                        || item.type == ControlItem.ControlType.color
                        || item.type == ControlItem.ControlType.thermostat)) {
                    return 2;
                }
                return 1;
            }
        });
        recyclerView.setLayoutManager(layoutManager);
        recyclerView.addItemDecoration(new CrossgridDividerDecoration(this));
        recyclerView.setAdapter(adapter);
    }

    private void updateTransportSubtitle() {
        if (getSupportActionBar() == null || isReorderMode) {
            return;
        }
        AndroidMRPC mrpc = MRPCActivity.mrpc();
        String label;
        if (mrpc == null) {
            label = "Offline";
        } else if (mrpc.isHttpProxy()) {
            label = "Proxy";
        } else {
            label = "Local Wi-Fi";
        }
        getSupportActionBar().setSubtitle(label);
    }

    private static class CrossgridDividerDecoration extends RecyclerView.ItemDecoration {
        private final Paint paint = new Paint();
        private final float thicknessPx;

        CrossgridDividerDecoration(Context context) {
            float density = context.getResources().getDisplayMetrics().density;
            thicknessPx = Math.max(1f, density);
            paint.setColor(ContextCompat.getColor(context, R.color.hairline));
            paint.setStyle(Paint.Style.FILL);
        }

        @Override
        public void onDrawOver(@NonNull Canvas c, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
            int childCount = parent.getChildCount();
            for (int i = 0; i < childCount; i++) {
                View child = parent.getChildAt(i);
                RecyclerView.LayoutParams rawLp = (RecyclerView.LayoutParams) child.getLayoutParams();
                float tx = child.getTranslationX();
                float ty = child.getTranslationY();
                float left = child.getLeft() + tx;
                float right = child.getRight() + tx;
                float top = child.getTop() + ty;
                float bottom = child.getBottom() + ty;

                // Shared bottom hairline across the cell
                c.drawRect(left, bottom - thicknessPx, right, bottom, paint);

                // Shared center vertical hairline between left and right columns
                if (rawLp instanceof GridLayoutManager.LayoutParams) {
                    GridLayoutManager.LayoutParams glp = (GridLayoutManager.LayoutParams) rawLp;
                    if (glp.getSpanSize() == 1 && glp.getSpanIndex() == 0) {
                        c.drawRect(right - thicknessPx, top, right, bottom, paint);
                    }
                }
            }
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        updateTransportSubtitle();
        MRPCResponses.queryServiceMap(this, null);
        WearSyncManager.syncControls(this);
        ControlStateStore.refreshAll(this, MRPCActivity.mrpc());
    }

    @Override
    protected void onTransportReady() {
        updateTransportSubtitle();
        MRPCResponses.queryServiceMap(this, null);
        ControlStateStore.refreshAll(this, MRPCActivity.mrpc());
    }

    private void createReorderHelper() {
        final Context ctx = this;
        reorderHelper = new ItemTouchHelper(
            new ItemTouchHelper.SimpleCallback(
                    ItemTouchHelper.LEFT | ItemTouchHelper.RIGHT | ItemTouchHelper.UP | ItemTouchHelper.DOWN,
                    ItemTouchHelper.LEFT | ItemTouchHelper.RIGHT
            ) {

                @Override
                public float getSwipeThreshold(RecyclerView.ViewHolder viewHolder) {
                    return 0.25f;
                }

                @Override
                public void onSelectedChanged(RecyclerView.ViewHolder viewHolder, int actionState) {
                    super.onSelectedChanged(viewHolder, actionState);
                    if (actionState == ItemTouchHelper.ACTION_STATE_DRAG && viewHolder != null) {
                        viewHolder.itemView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                        viewHolder.itemView.setScaleX(1.06f);
                        viewHolder.itemView.setScaleY(1.06f);
                        viewHolder.itemView.setAlpha(0.85f);
                    }
                }

                @Override
                public void clearView(RecyclerView recyclerView, RecyclerView.ViewHolder viewHolder) {
                    super.clearView(recyclerView, viewHolder);
                    float scale = isReorderMode ? 0.94f : 1.0f;
                    viewHolder.itemView.setScaleX(scale);
                    viewHolder.itemView.setScaleY(scale);
                    viewHolder.itemView.setAlpha(1.0f);
                    ControlSwitchDAO.saveControls(ctx);
                }

                @Override
                public boolean onMove(
                        RecyclerView recyclerView,
                        RecyclerView.ViewHolder viewHolder,
                        RecyclerView.ViewHolder target
                ) {
                    int selected = viewHolder.getBindingAdapterPosition();
                    int destination = target.getBindingAdapterPosition();
                    if (selected == RecyclerView.NO_POSITION || destination == RecyclerView.NO_POSITION) {
                        return false;
                    }
                    ControlSwitchDAO.moveControl(ctx, selected, destination);
                    adapter.notifyItemMoved(selected, destination);
                    return true;
                }

                @Override
                public void onSwiped(RecyclerView.ViewHolder viewHolder, int swipeDir) {
                    final int index = viewHolder.getBindingAdapterPosition();
                    if (index == RecyclerView.NO_POSITION) {
                        return;
                    }
                    final ControlItem removed = ControlSwitchDAO.removeControl(ctx, index);
                    adapter.notifyItemRemoved(index);

                    Snackbar.make(rootView, "Deleted " + removed.name, Snackbar.LENGTH_LONG)
                            .setAction("UNDO", new View.OnClickListener() {
                                @Override
                                public void onClick(View view) {
                                    int restoreIndex = Math.min(index, ControlSwitchDAO.getControls(ctx).size());
                                    ControlSwitchDAO.addControl(ctx, restoreIndex, removed);
                                    adapter.notifyItemInserted(restoreIndex);
                                    Snackbar.make(rootView, "Restored " + removed.name, Snackbar.LENGTH_SHORT).show();
                                }
                            })
                            .show();
                }
            });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        ControlSwitchDAO.saveControls(this);
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.options_menu, menu);
        menuItemConfirm = menu.findItem(R.id.confirm);
        menuItemAdd = menu.findItem(R.id.addcontrol);
        menuItemRefresh = menu.findItem(R.id.refresh);
        return true;
    }

    private void initiateScan() {
        IntentIntegrator integrator = new IntentIntegrator(this);
        integrator.setDesiredBarcodeFormats(IntentIntegrator.QR_CODE);
        integrator.setPrompt("Scan a barcode");
        integrator.setBeepEnabled(false);
        integrator.setBarcodeImageEnabled(false);
        integrator.initiateScan();
    }

    // Get the results:
    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        IntentResult result = IntentIntegrator.parseActivityResult(requestCode, resultCode, data);
        if (result != null) {
            if (result.getContents() == null) {
                Toast.makeText(this, "Cancelled", Toast.LENGTH_LONG).show();
            } else {
                ImportControlDialog.create(getFragmentManager(), result.getContents());
            }
        } else {
            super.onActivityResult(requestCode, resultCode, data);
        }
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.refresh) {
            MRPCActivity.refreshTransport(this);
            updateTransportSubtitle();
            MRPCResponses.queryServiceMap(this, null);
            ControlStateStore.refreshAll(this, MRPCActivity.mrpc());
            return true;
        } else if (id == R.id.scanlayout) {
            initiateScan();
            return true;
        } else if (id == R.id.generatescan) {
            String url = "https://zxing.org/w/chart?cht=qr&chs=500x500&chld=L&choe=UTF-8&chl=";
            url += Uri.encode(EnlightApp.Gson().toJson(ControlSwitchDAO.getControls(this)));
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setData(Uri.parse(url));
            startActivity(i);
            return true;
        } else if (id == R.id.addcontrol) {
            AddControlDialog.create(MRPCResponses.serviceMap, getFragmentManager());
            return true;
        } else if (id == R.id.confirm) {
            isReorderMode = false;
            menuItemConfirm.setVisible(false);
            menuItemAdd.setVisible(true);
            menuItemRefresh.setVisible(true);
            reorderHelper.attachToRecyclerView(null);
            adapter.setReorderMode(false);
            ControlSwitchDAO.saveControls(this);
            updateTransportSubtitle();
            return true;
        } else if (id == R.id.devices) {
            startActivity(new Intent(this, DeviceBrowserActivity.class));
            return true;
        } else if (id == R.id.reorder) {
            isReorderMode = true;
            menuItemConfirm.setVisible(true);
            menuItemAdd.setVisible(false);
            menuItemRefresh.setVisible(false);
            adapter.setReorderMode(true);
            reorderHelper.attachToRecyclerView(recyclerView);
            if (getSupportActionBar() != null) {
                getSupportActionBar().setSubtitle("Hold & drag • Swipe to delete");
            }
            return true;
        } else if (id == R.id.preferences) {
            startActivity(new Intent(this, EnlightPreferenceActivity.class));
            return true;
        } else {
            return super.onOptionsItemSelected(item);
        }
    }
}
