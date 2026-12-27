package app.bloodypipe;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.DocumentsContract;
import android.util.Log;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** What Blood asks a screen to do once, with the downloads' files and folder. */
final class Errands {
    /** The request code of the folder chooser. */
    static final int FOLDER = 1;

    private Errands() {}

    static void run(MainActivity screen, JSONObject errand) {
        switch (errand.optString("what")) {
            // Downloads work without the leave; only their notification needs it.
            case "notify" -> {
                if (Build.VERSION.SDK_INT >= 33 && screen.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    screen.requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 0);
                }
            }
            case "folder" -> {
                // With one of one's own chosen, the normal one is offered beside another.
                if (errand.optString("uri").isEmpty()) pick(screen);
                else {
                    boolean light = screen.getResources().getBoolean(R.bool.light);
                    new AlertDialog.Builder(screen, light ? android.R.style.Theme_Material_Light_Dialog_Alert : 0)
                            .setItems(new CharSequence[] {screen.getString(R.string.normal_folder), screen.getString(R.string.other_folder)}, (dialog, which) -> {
                                if (which == 0) Brain.it.tell("folder", "");
                                else pick(screen);
                            }).show();
                }
            }
            default -> use(screen, errand);
        }
    }

    private static void pick(MainActivity screen) {
        try {
            screen.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), FOLDER);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(screen, R.string.none, Toast.LENGTH_SHORT).show();
        }
    }

    /** With a finished file, once it is known to be there and ours to read. */
    private static void use(MainActivity screen, JSONObject errand) {
        String what = errand.optString("what"), mime = errand.optString("mime");
        Uri file = Uri.parse(errand.optString("uri"));
        long id = errand.optLong("id");
        String trouble = Store.trouble(screen, file);
        // Chosen again: Blood fetches it anew only when it is not there.
        if (what.equals("check")) Brain.it.tell("checked", trouble, id);
        else if (!trouble.isEmpty()) Brain.it.tell("unreadable", trouble, id);
        else if (what.equals("open")) screen.start(Intent.createChooser(
                new Intent(Intent.ACTION_VIEW).setDataAndType(file, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null));
        else if (what.equals("share")) {
            Intent send = new Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, file)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            // The chooser's preview reads it too.
            send.setClipData(ClipData.newRawUri(null, file));
            screen.start(Intent.createChooser(send, null));
        } else if (what.equals("checksum")) checksum(screen, file);
    }

    /** The folder chosen: kept leave to write in it, and told to Blood with the name it is shown by. */
    static void chosen(Context context, Uri tree) {
        context.getContentResolver().takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        String id = DocumentsContract.getTreeDocumentId(tree), name = "";
        // The phone's own storage says the path in the id, "primary:Movies/Bloodypipe"; others only a name.
        if ("com.android.externalstorage.documents".equals(tree.getAuthority())) name = id.substring(id.indexOf(':') + 1);
        else try (Cursor c = context.getContentResolver().query(DocumentsContract.buildDocumentUriUsingTree(tree, id),
                new String[] {DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) name = c.getString(0);
        }
        Brain.it.tell("folder", tree + " " + name);
    }

    /** The file's SHA-256, copied and shown, to compare with another's. */
    private static void checksum(Activity screen, Uri file) {
        Context app = screen.getApplicationContext();
        new Thread(() -> {
            String sum = null;
            try (InputStream in = app.getContentResolver().openInputStream(file)) {
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                byte[] buffer = new byte[1 << 16];
                int n;
                while ((n = in.read(buffer)) >= 0) digest.update(buffer, 0, n);
                StringBuilder hex = new StringBuilder();
                for (byte b : digest.digest()) hex.append(String.format("%02x", b & 0xff));
                sum = hex.toString();
            } catch (IOException | RuntimeException | NoSuchAlgorithmException e) {
                Log.w("Bloodypipe", "no checksum", e);
            }
            String made = sum;
            screen.runOnUiThread(() -> {
                if (made == null) Toast.makeText(app, R.string.unread, Toast.LENGTH_SHORT).show();
                if (made == null || screen.isDestroyed()) return;
                app.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("SHA-256", made));
                boolean light = screen.getResources().getBoolean(R.bool.light);
                AlertDialog shown = new AlertDialog.Builder(screen, light ? android.R.style.Theme_Material_Light_Dialog_Alert : 0).setTitle(R.string.checksum).setMessage(made)
                        .setPositiveButton(android.R.string.ok, null).show();
                ((TextView) shown.findViewById(android.R.id.message)).setTextIsSelectable(true);
                shown.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(screen.getColor(R.color.accent));
            });
        }, "checksum").start();
    }
}
