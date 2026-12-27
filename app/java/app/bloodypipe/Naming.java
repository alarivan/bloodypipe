package app.bloodypipe;

import android.graphics.drawable.Drawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;

/** A word that gives its place to a field while Blood asks for a name. */
final class Naming {
    private final View word;
    private final EditText field;

    Naming(View word, EditText field) {
        this.word = word;
        this.field = field;
        // Over an empty field's word the caret would stand in its middle. Seen through, it still offers Paste. Android
        // loads a field's caret only once, so it is this one that changes.
        Drawable caret = field.getTextCursorDrawable();
        field.addTextChangedListener(new TextWatcher() {
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                caret.setAlpha(text.length() == 0 && field.getHint() != null ? 0 : 255);
            }

            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}

            @Override public void afterTextChanged(Editable text) {}
        });
        field.setOnEditorActionListener((v, action, key) -> {
            // The field and the keyboard stay while the name is refused.
            Brain.it.tell("named", field.getText().toString());
            return true;
        });
    }

    /** "new playlist" as naming.xml has it, and "download" beside it. */
    static Naming playlist(View both) {
        View word = both.findViewById(R.id.word);
        word.setOnClickListener(v -> Brain.it.tell("new_playlist"));
        both.findViewById(R.id.download).setOnClickListener(v -> Brain.it.tell("download"));
        return new Naming(word, both.findViewById(R.id.typed));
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
