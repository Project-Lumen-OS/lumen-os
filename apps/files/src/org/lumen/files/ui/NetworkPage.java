// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.ui;

import android.content.Context;
import android.os.Handler;
import android.view.View;

import org.lumen.files.R;
import org.lumen.files.data.DlnaFs;
import org.lumen.files.data.SmbFinder;
import org.lumen.files.data.SmbFs;
import org.lumen.files.model.Fs;
import org.lumen.files.model.Upnp;
import org.lumen.files.net.NetServers;
import org.lumen.files.net.Smb2;
import org.lumen.ui.page.Ask;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;

/** The page Network: a row for each server and one to add another, the panel of a saved server, and the form with its address and login. */
final class NetworkPage {
    /** Where a row leads to. */
    interface Go {
        /** Into {@code fs} at {@code path}; {@code row} has the focus when the user comes back. */
        void into(Fs fs, String path, String label, String row);

        /** The rows have changed. */
        void show(String focus);
    }

    private final Context mContext;
    private final Handler mMain;
    private final ExecutorService mIo;
    private final Words mWords;
    private final Network mNetwork;
    private final FileRows mRows;
    private final Sheet mSheet;
    private final Ask mCard;
    private final Go mGo;

    NetworkPage(Context c, Handler main, ExecutorService io, Words words, Network network, FileRows rows, Sheet sheet, Ask card, Go go) {
        mContext = c;
        mMain = main;
        mIo = io;
        mWords = words;
        mNetwork = network;
        mRows = rows;
        mSheet = sheet;
        mCard = card;
        mGo = go;
    }

    private String text(int id) {
        return mContext.getString(id);
    }

    List<View> rows() {
        List<View> out = new ArrayList<>();
        List<NetServers.Server> saved = mNetwork.saved();
        for (NetServers.Server s : saved) {
            Box b = mRows.row(R.drawable.lumen_ic_server, s.label(), text(R.string.files_smb_sub), null, s.host, row(s), () -> open(s));
            b.setTag(s);
            out.add(b);
        }
        for (SmbFinder.Found f : mNetwork.found(saved)) {
            out.add(mRows.row(R.drawable.lumen_ic_lan, f.name, text(R.string.net_found), null, f.host, "f:" + f.host, () -> form(server(f), true)));
        }
        for (Upnp.Device d : mNetwork.media()) {
            String row = "d:" + d.udn;
            out.add(mRows.row(R.drawable.lumen_ic_movie, d.name, text(R.string.files_dlna_sub), null, "", row, () -> mGo.into(new DlnaFs(d), Upnp.ROOT, d.name, row)));
        }
        out.add(mRows.row(R.drawable.lumen_ic_add, text(R.string.net_add), text(R.string.net_sub), null, "", "add", () -> form(NetServers.create(), true)));
        if (mNetwork.searching()) {
            Box b = mRows.row(R.drawable.lumen_ic_refresh, text(R.string.files_net_searching), "", null, "", null, () -> { });
            b.setFocusable(false);
            out.add(b);
        }
        return out;
    }

    private static String row(NetServers.Server s) {
        return "s:" + s.id;
    }

    private static NetServers.Server server(SmbFinder.Found f) {
        NetServers.Server s = NetServers.create();
        s.host = f.host;
        s.name = f.name;
        s.port = f.port > 0 ? f.port : Smb2.DEFAULT_PORT;
        return s;
    }

    private void open(NetServers.Server s) {
        if (s.password == null) {
            form(s, false);
            return;
        }
        SmbFs fs = new SmbFs(s);
        mGo.into(fs, fs.start(), s.label(), row(s));
    }

    /** The panel of a held OK on a saved server. */
    void menu(NetServers.Server s) {
        List<Sheet.Action> a = new ArrayList<>();
        a.add(new Sheet.Action(R.drawable.lumen_ic_server, text(R.string.files_menu_open), () -> open(s)));
        a.add(new Sheet.Action(R.drawable.lumen_ic_edit, text(R.string.net_edit), () -> form(s, false)));
        a.add(new Sheet.Action(R.drawable.lumen_ic_delete, text(R.string.files_delete), () ->
                mCard.confirmLoss(mContext.getString(R.string.files_delete_confirm, s.label()), null, text(R.string.files_delete), text(R.string.files_cancel), () -> {
                    NetServers.delete(mContext, s.id);
                    mGo.show(null);
                })));
        mSheet.show(s.label(), s.host, a);
    }

    // ------------------------------------------------------------------ the form

    private void form(NetServers.Server s, boolean isNew) {
        Ask.Field[] f = {
                new Ask.Field(text(R.string.net_address), s.port == Smb2.DEFAULT_PORT ? s.host : s.host + ":" + s.port, text(R.string.net_address_hint)),
                new Ask.Field(text(R.string.net_login), s.login, text(R.string.net_login_hint)),
                new Ask.Field(text(R.string.net_password), s.password == null ? "" : s.password, "").secret(),
                new Ask.Field(text(R.string.net_share), s.share, text(R.string.net_all_shares)) };
        mCard.form(text(isNew ? R.string.net_add : R.string.net_edit), text(R.string.net_sub), f, text(R.string.net_connect), text(R.string.files_cancel), v -> {
            NetServers.Server n = typed(s, v);
            if (n.host.isEmpty()) return text(R.string.net_err_address);
            connect(n);
            return text(R.string.net_connecting);
        });
    }

    /** {@code s} with what stands in the fields: "host" or "host:port", login, password, share. */
    static NetServers.Server typed(NetServers.Server s, String[] v) {
        NetServers.Server n = s.copy();
        n.host = v[0].trim();
        n.port = Smb2.DEFAULT_PORT;
        int c = n.host.lastIndexOf(':');
        if (c > 0 && n.host.indexOf(':') == c) {
            try {
                n.port = Integer.parseInt(n.host.substring(c + 1));
                n.host = n.host.substring(0, c);
            } catch (NumberFormatException ignored) {
                // no port: the whole word is the name of the server
            }
        }
        if (n.name == null || n.name.isEmpty()) n.name = n.host;
        n.login = v[1].trim();
        n.password = v[2];
        n.share = v[3].trim().replace("/", "").replace("\\", "");
        return n;
    }

    /** A server is saved when it has answered; until then the form stays, with what is wrong. */
    private void connect(NetServers.Server s) {
        mIo.execute(() -> {
            String err = null;
            try (Smb2 conn = Smb2.connect(s.host, s.port, s.login, s.password)) {
                if (!s.share.isEmpty()) conn.treeConnect(s.share);
            } catch (IOException x) {
                err = mWords.error(x);
            }
            final String wrong = err;
            mMain.post(() -> {
                if (wrong != null) {
                    mCard.error(wrong);
                    return;
                }
                NetServers.save(mContext, s);
                mCard.hide();
                open(s);
            });
        });
    }
}
