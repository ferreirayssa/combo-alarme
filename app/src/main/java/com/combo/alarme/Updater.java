package com.combo.alarme;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;

/**
 * Atualização sem internet no app: mostra a versão instalada e abre a página de
 * Releases do GitHub no navegador (o app não tem permissão de internet, para o
 * Play Protect não o tratar como nocivo).
 */
final class Updater {
    static final String RELEASES_PAGE = "https://github.com/ferreirayssa/combo-alarme/releases/latest";

    private Updater() { }

    static long currentCode(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
        } catch (Exception e) { return 0; }
    }

    static String currentName(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; }
        catch (Exception e) { return "?"; }
    }

    static boolean openReleases(Context c) {
        try {
            c.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(RELEASES_PAGE)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (Exception e) { return false; }
    }
}
