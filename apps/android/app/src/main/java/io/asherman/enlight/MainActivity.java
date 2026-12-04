package io.asherman.enlight;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import com.google.android.material.snackbar.Snackbar;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.ItemTouchHelper;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.Toast;

import io.asherman.enlight.browser.DeviceBrowserActivity;
import io.asherman.enlight.control.ControlItem;
import io.asherman.enlight.control.ControlListAdapter;
import io.asherman.enlight.control.ControlSwitchDAO;
import io.asherman.enlight.dialog.AddControlDialog;
import io.asherman.enlight.dialog.ImportControlDialog;
import io.asherman.enlight.util.MRPCResponses;
import io.asherman.enlight.util.Preferences;
import io.asherman.enlight.wear.WearSyncManager;
import com.google.gson.JsonElement;
import com.google.zxing.integration.android.IntentIntegrator;
import com.google.zxing.integration.android.IntentResult;

import net.vector57.android.mrpc.MRPCActivity;
import net.vector57.mrpc.Message;
import net.vector57.mrpc.Result;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;

public class MainActivity extends MRPCActivity {

    private static String TAG = "MainActivity";

    private CoordinatorLayout rootView;
    private RecyclerView recyclerView;
    private ItemTouchHelper reorderHelper;
    private MenuItem menuItemConfirm;
    private MenuItem menuItemAdd;
    private MenuItem menuItemRefresh;
    private static MainActivity single;

    public static void notifyDataSetChanged() {
        if(single != null && single.recyclerView != null)
            single.recyclerView.getAdapter().notifyDataSetChanged();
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
        recyclerView.setLayoutManager(new GridLayoutManager(this, 3));

        recyclerView.setAdapter(new ControlListAdapter(ControlSwitchDAO.getControls(this)));
    }

    @Override
    protected void onStart() {
        super.onStart();
        MRPCResponses.queryServiceMap(this, null);
        WearSyncManager.syncControls(this);
    }

    private void createReorderHelper() {
        final Context ctx = this;
        reorderHelper = new ItemTouchHelper(
            new ItemTouchHelper.SimpleCallback(
                    ItemTouchHelper.LEFT | ItemTouchHelper.RIGHT | ItemTouchHelper.UP | ItemTouchHelper.DOWN, // Drag direction
                    ItemTouchHelper.RIGHT |ItemTouchHelper.RIGHT  // Swipe direction
            ) {

                @Override
                public boolean onMove(
                        RecyclerView recyclerView,
                        RecyclerView.ViewHolder viewHolder,
                        RecyclerView.ViewHolder target
                ) {
                    int selected = viewHolder.getAdapterPosition();
                    int destination = target.getAdapterPosition();
                    ControlSwitchDAO.addControl(ctx, destination, ControlSwitchDAO.removeControl(ctx, selected));
                    recyclerView.getAdapter().notifyItemMoved(selected, destination);
                    return true;
                }

                @Override
                public void onSwiped(RecyclerView.ViewHolder viewHolder, int swipeDir) {

                    final int index = recyclerView.getChildAdapterPosition(viewHolder.itemView);
                    final ControlItem removed = ControlSwitchDAO.removeControl(ctx, index);

                    recyclerView.getAdapter().notifyItemRemoved(index);

                    Snackbar.make(rootView, "Deleted switch", Snackbar.LENGTH_LONG)
                            .setAction("UNDO", new View.OnClickListener() {
                                @Override
                                public void onClick(View view) {
                                    ControlSwitchDAO.addControl(ctx, index, removed);
                                    recyclerView.getAdapter().notifyDataSetChanged();
                                    Snackbar.make(rootView, "Switch Restored", Snackbar.LENGTH_SHORT).show();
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
        if(result != null) {
            if(result.getContents() == null) {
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
            MRPCResponses.queryServiceMap(this, null);
            for(int i = 0; i < recyclerView.getChildCount(); i++) {
                ((ControlListAdapter.ControlViewHolder)recyclerView.findViewHolderForLayoutPosition(i)).queryControlState();
            }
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
            menuItemConfirm.setVisible(false);
            menuItemAdd.setVisible(true);
            menuItemRefresh.setVisible(true);
            reorderHelper.attachToRecyclerView(null);
            return true;
        } else if (id == R.id.devices) {
            startActivity(new Intent(this, DeviceBrowserActivity.class));
            return true;
        } else if (id == R.id.reorder) {
            menuItemConfirm.setVisible(true);
            menuItemAdd.setVisible(false);
            menuItemRefresh.setVisible(false);
            reorderHelper.attachToRecyclerView(recyclerView);
            return true;
        } else if (id == R.id.preferences) {
            startActivity(new Intent(this, EnlightPreferenceActivity.class));
            return true;
        } else {
            return super.onOptionsItemSelected(item);
        }
    }
}
