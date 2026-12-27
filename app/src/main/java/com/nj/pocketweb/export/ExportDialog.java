package com.nj.pocketweb.export;

import android.app.Activity;
import android.content.Context;
import android.text.InputType;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

/** The "Export APK" form: app identity, look and the WebView switches. */
public final class ExportDialog {

    public interface OnDone {
        void run(ExportOptions options);
    }

    private ExportDialog() {
    }

    public static void show(Activity activity, ExportOptions start, OnDone done) {
        show(activity, start, null, done);
    }

    /** iconCandidates: absolute paths of images in the project that can be the app icon. */
    public static void show(Activity activity, ExportOptions start,
                            java.util.List<String> iconCandidates, OnDone done) {
        Context ctx = activity;
        int pad = (int) (20 * activity.getResources().getDisplayMetrics().density);

        LinearLayout form = new LinearLayout(ctx);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(pad, pad / 2, pad, 0);

        EditText appName = field(ctx, form, "Application name", start.appName, pad);
        EditText packageName = field(ctx, form, "Package name", start.packageName, pad);
        EditText versionName = field(ctx, form, "Version name", start.versionName, pad);
        EditText versionCode = field(ctx, form, "Version code", String.valueOf(start.versionCode), pad);
        versionCode.setInputType(InputType.TYPE_CLASS_NUMBER);
        EditText homepage = field(ctx, form, "Homepage", start.homepage, pad);
        EditText titleColor = field(ctx, form, "Title bar colour", start.titleBarColor, pad);

        TextView rotLabel = new TextView(ctx);
        rotLabel.setText("Screen rotation");
        form.addView(rotLabel);
        Spinner rotation = new Spinner(ctx);
        rotation.setAdapter(new ArrayAdapter<>(ctx, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Auto rotate", "Portrait", "Landscape"}));
        rotation.setSelection("portrait".equals(start.rotation) ? 1
                : "landscape".equals(start.rotation) ? 2 : 0);
        form.addView(rotation);

        final String[] sdkLabels = {
                "Android 4.4 (API 19)", "Android 5.0 (API 21)", "Android 6.0 (API 23)",
                "Android 7.0 (API 24)", "Android 8.0 (API 26)", "Android 9 (API 28)",
                "Android 10 (API 29)", "Android 11 (API 30)", "Android 12 (API 31)",
                "Android 13 (API 33)", "Android 14 (API 34)", "Android 15 (API 35)",
                "Android 16 (API 36)"};
        final int[] sdkCodes = {19, 21, 23, 24, 26, 28, 29, 30, 31, 33, 34, 35, 36};

        TextView minLabel = new TextView(ctx);
        minLabel.setText("Minimum Android version");
        form.addView(minLabel);
        Spinner minSdk = new Spinner(ctx);
        minSdk.setAdapter(new ArrayAdapter<>(ctx, android.R.layout.simple_spinner_dropdown_item,
                sdkLabels));
        minSdk.setSelection(indexOfSdk(sdkCodes, start.minSdk));
        form.addView(minSdk);

        TextView targetLabel = new TextView(ctx);
        targetLabel.setText("Target Android version");
        form.addView(targetLabel);
        Spinner targetSdk = new Spinner(ctx);
        targetSdk.setAdapter(new ArrayAdapter<>(ctx, android.R.layout.simple_spinner_dropdown_item,
                sdkLabels));
        targetSdk.setSelection(indexOfSdk(sdkCodes, start.targetSdk));
        form.addView(targetSdk);

        Switch fullscreen = toggle(ctx, form, "Fullscreen mode", start.fullscreen);
        Switch hideTitle = toggle(ctx, form, "Hide title bar", start.hideTitleBar);
        Switch longPress = toggle(ctx, form, "Allow long press", start.allowLongPress);
        Switch loading = toggle(ctx, form, "Show loading UI", start.showLoading);
        Switch zoom = toggle(ctx, form, "Allow zoom", start.allowZoom);
        Switch pcMode = toggle(ctx, form, "PC mode", start.pcMode);
        Switch autoplay = toggle(ctx, form, "Allow media autoplay", start.mediaAutoplay);
        Switch swipe = toggle(ctx, form, "Allow swipe to refresh", start.swipeRefresh);
        Switch camera = toggle(ctx, form, "Allow using camera", start.allowCamera);
        Switch mic = toggle(ctx, form, "Allow using microphone", start.allowMicrophone);
        Switch storage = toggle(ctx, form, "Allow storage access", start.allowStorage);
        Switch location = toggle(ctx, form, "Allow location", start.allowLocation);
        Switch notifications = toggle(ctx, form, "Allow notifications", start.allowNotifications);
        Switch vibrate = toggle(ctx, form, "Allow vibration", start.allowVibrate);

        Switch splash = toggle(ctx, form, "Show splash screen", start.showSplash);
        EditText splashColor = field(ctx, form, "Splash colour", start.splashColor, pad);

        TextView iconLabel = new TextView(ctx);
        iconLabel.setText("App icon");
        form.addView(iconLabel);
        Spinner iconSpinner = new Spinner(ctx);
        final java.util.List<String> icons = new java.util.ArrayList<>();
        java.util.List<String> iconLabels = new java.util.ArrayList<>();
        iconLabels.add("Default icon");
        if (iconCandidates != null) {
            for (String path : iconCandidates) {
                icons.add(path);
                iconLabels.add(new java.io.File(path).getName());
            }
        }
        iconSpinner.setAdapter(new ArrayAdapter<>(ctx, android.R.layout.simple_spinner_dropdown_item,
                iconLabels));
        form.addView(iconSpinner);

        TextView rtLabel = new TextView(ctx);
        rtLabel.setText("Runtimes bundled in the APK");
        form.addView(rtLabel);
        Switch rtPhp = toggle(ctx, form, "PHP runtime", start.runtimePhp);
        Switch rtNode = toggle(ctx, form, "Node.js runtime", start.runtimeNode);
        Switch rtPython = toggle(ctx, form, "Python runtime", start.runtimePython);

        ScrollView scroll = new ScrollView(ctx);
        scroll.addView(form);

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("Export APK")
                .setView(scroll)
                .setPositiveButton("Export", null)
                .setNegativeButton("Cancel", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    ExportOptions o = new ExportOptions();
                    o.appName = text(appName, start.appName);
                    o.packageName = text(packageName, start.packageName);
                    o.versionName = text(versionName, start.versionName);
                    try {
                        o.versionCode = Integer.parseInt(text(versionCode, "1"));
                    } catch (NumberFormatException e) {
                        versionCode.setError("A number is needed");
                        return;
                    }
                    o.homepage = text(homepage, start.homepage);
                    o.titleBarColor = text(titleColor, start.titleBarColor);
                    o.rotation = rotation.getSelectedItemPosition() == 1 ? "portrait"
                            : rotation.getSelectedItemPosition() == 2 ? "landscape" : "auto";
                    o.fullscreen = fullscreen.isChecked();
                    o.hideTitleBar = hideTitle.isChecked();
                    o.allowLongPress = longPress.isChecked();
                    o.showLoading = loading.isChecked();
                    o.allowZoom = zoom.isChecked();
                    o.pcMode = pcMode.isChecked();
                    o.mediaAutoplay = autoplay.isChecked();
                    o.swipeRefresh = swipe.isChecked();
                    o.allowCamera = camera.isChecked();
                    o.allowMicrophone = mic.isChecked();
                    o.allowStorage = storage.isChecked();
                    o.allowLocation = location.isChecked();
                    o.allowNotifications = notifications.isChecked();
                    o.allowVibrate = vibrate.isChecked();
                    o.showSplash = splash.isChecked();
                    o.splashColor = text(splashColor, start.splashColor);
                    int iconChoice = iconSpinner.getSelectedItemPosition();
                    o.iconPath = iconChoice > 0 && iconChoice - 1 < icons.size()
                            ? icons.get(iconChoice - 1) : null;
                    o.minSdk = sdkCodes[minSdk.getSelectedItemPosition()];
                    o.targetSdk = sdkCodes[targetSdk.getSelectedItemPosition()];
                    if (o.targetSdk < o.minSdk) {
                        Toast.makeText(activity, "Target Android must be at least the minimum",
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    o.runtimePhp = rtPhp.isChecked();
                    o.runtimeNode = rtNode.isChecked();
                    o.runtimePython = rtPython.isChecked();
                    if ("php".equals(o.type) && !o.runtimePhp
                            || "node".equals(o.type) && !o.runtimeNode
                            || "python".equals(o.type) && !o.runtimePython) {
                        Toast.makeText(activity, "This project needs its runtime bundled",
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    dialog.dismiss();
                    done.run(o);
                }));
        dialog.show();
    }

    private static int indexOfSdk(int[] codes, int sdk) {
        for (int i = 0; i < codes.length; i++) {
            if (codes[i] == sdk) {
                return i;
            }
        }
        return 4;
    }

    private static EditText field(Context ctx, LinearLayout form, String hint, String value,
                                  int pad) {
        TextView label = new TextView(ctx);
        label.setText(hint);
        form.addView(label);
        EditText field = new EditText(ctx);
        field.setHint(hint);
        field.setText(value == null ? "" : value);
        form.addView(field);
        return field;
    }

    private static Switch toggle(Context ctx, LinearLayout form, String label, boolean checked) {
        Switch sw = new Switch(ctx);
        sw.setText(label);
        sw.setChecked(checked);
        form.addView(sw);
        return sw;
    }

    private static String text(EditText field, String fallback) {
        String value = field.getText().toString().trim();
        return value.isEmpty() ? fallback : value;
    }
}
