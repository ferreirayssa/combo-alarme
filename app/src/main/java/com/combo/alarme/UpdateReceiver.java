package com.combo.alarme;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;

/** Resposta do instalador do Android depois do "Atualizar". */
public class UpdateReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            // O Android pede para a pessoa confirmar a instalação
            Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) {
                // Abre a confirmação a partir da tela do app (abrir pelo receiver pode ser barrado pelo Android)
                MainActivity a = Updater.act.get();
                if (a != null && !a.isFinishing()) {
                    a.runOnUiThread(() -> {
                        try { a.startActivity(confirm); }
                        catch (Exception e) { Updater.busy = false; Updater.error("instalar", e.getMessage()); }
                    });
                    return;
                }
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try { c.startActivity(confirm); return; } catch (Exception ignored) { }
            }
        }
        Updater.busy = false;
        if (st == PackageInstaller.STATUS_SUCCESS) return; // o app novo já substituiu este
        Updater.error(st == PackageInstaller.STATUS_FAILURE_ABORTED ? "cancelado" :
                st == PackageInstaller.STATUS_FAILURE_CONFLICT || st == PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ? "assinatura" :
                st == PackageInstaller.STATUS_FAILURE_BLOCKED ? "bloqueado" : "instalar",
                i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
    }
}
