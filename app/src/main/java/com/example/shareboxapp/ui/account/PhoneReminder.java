package com.example.shareboxapp.ui.account;

import android.app.Dialog;
import android.os.Bundle;
import android.text.InputType;
import android.widget.EditText;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;
import androidx.lifecycle.ViewModelProvider;
import com.example.shareboxapp.R;
import com.example.shareboxapp.databinding.ComponentFieldBinding;
import com.example.shareboxapp.ui.SupabaseSessionViewModel;

public final class PhoneReminder extends DialogFragment {
    private static final String UID = "uid";
    private SupabaseSessionViewModel session;
    private String uid;

    public static PhoneReminder create(String uid) {
        PhoneReminder dialog = new PhoneReminder();
        Bundle args = new Bundle();
        args.putString(UID, uid);
        dialog.setArguments(args);
        return dialog;
    }

    static boolean valid(EditText field) {
        if (field.getText().toString().matches("[0-9]{9,11}")) return true;
        field.setError(field.getContext().getString(R.string.sb_phone_invalid));
        field.requestFocus();
        return false;
    }

    @Override public void onDismiss(@NonNull android.content.DialogInterface dialog) {
        super.onDismiss(dialog);
        if (isAdded()) getParentFragmentManager().setFragmentResult("phoneReminderClosed", new Bundle());
    }

    @NonNull @Override public Dialog onCreateDialog(Bundle state) {
        session = new ViewModelProvider(requireActivity()).get(SupabaseSessionViewModel.class);
        uid = requireArguments().getString(UID);
        setCancelable(false);
        ComponentFieldBinding field = ComponentFieldBinding.inflate(requireActivity().getLayoutInflater());
        int gap = getResources().getDimensionPixelSize(R.dimen.sb_page);
        field.getRoot().setPadding(gap, gap, gap, 0);
        field.fieldTitle.setText(R.string.sb_phone_label);
        EditText input = field.fieldInput;
        input.setInputType(InputType.TYPE_CLASS_PHONE);
        input.setHint(R.string.sb_phone_hint);
        AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setTitle(R.string.sb_phone_prompt)
                .setMessage(R.string.sb_phone_note)
                .setView(field.getRoot())
                .setNegativeButton(R.string.sb_phone_later, (d, which) -> session.dismissPhoneReminder(uid))
                .setPositiveButton(R.string.sb_phone_save, null)
                .create();
        dialog.setOnShowListener(d -> {
            if (!session.needsPhoneReminder(uid)) {
                dismissAllowingStateLoss();
                return;
            }
            var save = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            var later = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
            save.setOnClickListener(v -> {
                if (!valid(input)) return;
                save.setEnabled(false);
                later.setEnabled(false);
                input.setEnabled(false);
                session.savePhone(uid, input.getText().toString(), (stored, error) -> {
                    if (error == null) session.dismissPhoneReminder(uid);
                    if (!isAdded() || getDialog() != dialog) return;
                    if (error == null) {
                        dismissAllowingStateLoss();
                    } else {
                        save.setEnabled(true);
                        later.setEnabled(true);
                        input.setEnabled(true);
                        input.setError(getString(R.string.sb_phone_error));
                        input.requestFocus();
                    }
                });
            });
        });
        session.observe().observe(this, current -> {
            if (current.account == null || !uid.equals(current.account.id)) dismissAllowingStateLoss();
        });
        return dialog;
    }
}
