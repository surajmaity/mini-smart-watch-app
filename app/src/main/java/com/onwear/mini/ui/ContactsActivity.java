package com.onwear.mini.ui;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.database.Cursor;
import android.os.Bundle;
import android.provider.ContactsContract.CommonDataKinds.Phone;
import android.widget.LinearLayout;

import com.onwear.mini.R;
import com.onwear.mini.ble.Watch;
import com.onwear.mini.ble.WatchCommands;
import com.onwear.mini.data.Prefs;

import java.util.ArrayList;
import java.util.List;

/** Favourite contacts on the watch. Android's own picker hands over one number at a time, without a permission. */
public class ContactsActivity extends Page {

    private static final int PICK = 1;
    private List<String[]> contacts;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        title("Contacts");
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (contacts == null && client.isReady()) {
            watch(this::read, null);
        }
    }

    private void read() throws Exception {
        List<String[]> list = Watch.contacts(client);
        runOnUiThread(() -> contacts = list);
    }

    @Override
    protected void build() {
        if (!needWatch()) {
            return;
        }
        if (contacts == null) {
            Ui.note(body, "Reading contacts…");
            return;
        }
        Ui.note(body, "Up to " + WatchCommands.MAX_CONTACTS + " people on your watch.");
        if (!contacts.isEmpty()) {
            LinearLayout card = Ui.card(body);
            for (String[] c : contacts) {
                android.widget.ImageButton remove = Ui.icon(this, R.drawable.ic_delete, "Remove " + c[0], v -> {
                    List<String[]> next = new ArrayList<>(contacts);
                    next.remove(c);
                    save(next);
                });
                remove.setImageTintList(android.content.res.ColorStateList.valueOf(getColor(R.color.muted)));
                Ui.row(card, c[0], c[1], remove, null);
                Ui.margins(remove, 12, 0, -17, 0); // the bin itself ends where the other rows end
            }
        }
        if (contacts.size() < WatchCommands.MAX_CONTACTS) {
            Ui.button(body, "Add contact", true, v -> {
                try {
                    startActivityForResult(new Intent(Intent.ACTION_PICK, Phone.CONTENT_URI), PICK);
                } catch (ActivityNotFoundException e) {
                    toast("No contacts app on this phone");
                }
            });
        }
    }

    private void save(List<String[]> next) {
        watch(() -> {
            BluetoothDevice device = getSystemService(BluetoothManager.class).getAdapter()
                    .getRemoteDevice(Prefs.mac(this));
            if (!next.isEmpty() && device.getBondState() == BluetoothDevice.BOND_NONE) {
                // Watches with contacts want a Bluetooth pairing too (a/e/c.java, line 1471).
                client.send(WatchCommands.CMD_SYSTEM, WatchCommands.KEY_BOND, null);
                device.createBond();
            }
            Watch.setContacts(client, next);
            read();
        }, null);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK || result != RESULT_OK || data == null || data.getData() == null || contacts == null) {
            return;
        }
        try (Cursor c = getContentResolver().query(data.getData(),
                new String[]{Phone.DISPLAY_NAME, Phone.NUMBER}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(1) != null) {
                List<String[]> next = new ArrayList<>(contacts);
                next.add(new String[]{c.getString(0) == null ? c.getString(1) : c.getString(0), c.getString(1)});
                save(next);
            }
        }
    }
}
