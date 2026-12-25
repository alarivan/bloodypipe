package app.bloodpipe;

import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;

/** A word that gives its place to a field while Blood asks for a name. */
final class Naming {
    private final View word;
    private final EditText field;

    /** @param tells the event that takes the name typed */
    Naming(View word, EditText field, String tells) {
        this.word = word;
        this.field = field;
        field.setOnEditorActionListener((v, action, key) -> {
            // The field and the keyboard stay while the name is refused.
            Brain.it.tell(tells, field.getText().toString());
            return true;
        });
    }

    /** "new playlist" as naming.xml has it, and "download" beside it. */
    static Naming playlist(View both) {
        View word = both.findViewById(R.id.word);
        word.setOnClickListener(v -> Brain.it.tell("new_playlist"));
        both.findViewById(R.id.download).setOnClickListener(v -> Brain.it.tell("download"));
        return new Naming(word, both.findViewById(R.id.typed), "named");
    }

    private boolean isOpen() {
        return field.getVisibility() == View.VISIBLE;
    }

    /** @param name what the field opens with; null closes it */
    void show(String name) {
        boolean open = name != null;
        if (open == isOpen()) return;
        word.setVisibility(open ? View.GONE : View.VISIBLE);
        field.setVisibility(open ? View.VISIBLE : View.GONE);
        InputMethodManager keyboard = field.getContext().getSystemService(InputMethodManager.class);
        if (open) {
            field.setText(name);
            field.setSelection(field.length());
            field.requestFocus();
            // The keyboard comes only to a field that was laid out.
            field.post(() -> keyboard.showSoftInput(field, 0));
        } else {
            keyboard.hideSoftInputFromWindow(field.getWindowToken(), 0);
            field.clearFocus();
        }
    }
}
