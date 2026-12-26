// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.screen;

import android.app.Activity;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;

import org.lumen.home.App;
import org.lumen.home.Launch;
import org.lumen.home.R;
import org.lumen.home.data.Card;
import org.lumen.home.model.HomeLayout;
import org.lumen.home.model.UpdateOffer;
import org.lumen.home.proj.ProjectorBridge;
import org.lumen.home.ui.ContextPanel;
import org.lumen.home.ui.ListPanel;
import org.lumen.ui.TvFocus;

import java.util.ArrayList;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** The menus in the side panel that a held OK opens on a tile: of an app, a folder, a card of Continue watching, and of the update chip. */
public final class TileMenus {
    private static final int[] FOLDER_NAMES = { R.string.folder_video, R.string.folder_music, R.string.folder_games,
            R.string.folder_tools, R.string.folder_other };

    private final Activity mActivity;
    private final App mApp;
    private final ContextPanel mPanel;
    private final HomeContent mContent;
    private final AppMove mMove;
    private final UpdateNotice mUpdate;
    private final BiConsumer<Card, Boolean> mOpenFolder;
    private final Consumer<Card> mRemove;

    /** {@code openFolder} gets a folder and whether it stands on the dock; {@code remove} takes a card out of the Continue row. */
    public TileMenus(Activity a, App app, ContextPanel panel, HomeContent content, AppMove move, UpdateNotice update,
                     BiConsumer<Card, Boolean> openFolder, Consumer<Card> remove) {
        mActivity = a;
        mApp = app;
        mPanel = panel;
        mContent = content;
        mMove = move;
        mUpdate = update;
        mOpenFolder = openFolder;
        mRemove = remove;
    }

    /** A row that closes the panel and does something. */
    private ListPanel.Item item(int icon, int text, Runnable then) {
        return ListPanel.Item.action(mActivity, icon, text, () -> {
            mPanel.close();
            then.run();
        });
    }

    // ------------------------------------------------------------------ an app

    /**
     * An app at {@code index} of the top level or of the open {@code folder} (null: none). {@code dock}: the menu was asked for on
     * the dock, not on the Apps page.
     */
    public void app(Card k, int index, String folder, boolean dock) {
        if (k.kind == Card.FOLDER) {
            folder(k, index, dock);
            return;
        }
        ArrayList<ListPanel.Item> it = new ArrayList<>();
        it.add(item(R.drawable.ic_open, R.string.menu_open, () -> Launch.open(mActivity, k)).tag("app:open"));
        it.add(item(R.drawable.ic_move, R.string.menu_move, () -> move(index)).tag("app:move"));
        if (folder != null) {
            it.add(item(org.lumen.icons.R.drawable.lumen_ic_move_to, R.string.menu_out_of_folder,
                    () -> edit(l -> l.removeFromFolder(k.pkg, mContent.data().dockTokens()))).tag("app:out"));
        } else {
            it.add(ListPanel.Item.action(mActivity, org.lumen.icons.R.drawable.lumen_ic_move_to, R.string.menu_to_folder,
                    () -> pickFolder(k)).tag("app:folder"));
        }
        it.add(item(R.drawable.ic_eye_off, R.string.menu_hide_app, () -> edit(l -> {
            l.hidden.add(k.pkg);
            l.shown.remove(k.pkg);
            return true;
        })).tag("app:hide"));
        it.add(item(R.drawable.ic_info, R.string.menu_app_info, () -> Launch.appInfo(mActivity, k.pkg)));
        if (!k.system) it.add(item(R.drawable.ic_trash, R.string.menu_uninstall, () -> Launch.uninstall(mActivity, k.pkg)));
        mPanel.open(k.title, null, it);
    }

    private void move(int index) {
        mMove.start(index);
        TvFocus.toast(mActivity, R.string.move_hint, false);
    }

    private void edit(Predicate<HomeLayout> edit) {
        mContent.edit(edit, HomeContent.After.RELOAD);
    }

    // ------------------------------------------------------------------ a folder

    /** Open it, move it, rename it, delete it (its apps come back where it stood). */
    private void folder(Card k, int index, boolean dock) {
        final String id = HomeLayout.folderId(k.id);
        ArrayList<ListPanel.Item> it = new ArrayList<>();
        it.add(item(org.lumen.icons.R.drawable.lumen_ic_folder, R.string.menu_open, () -> mOpenFolder.accept(k, dock)).tag("folder:open"));
        it.add(item(R.drawable.ic_move, R.string.menu_move, () -> move(index)).tag("folder:move"));
        it.add(ListPanel.Item.action(mActivity, org.lumen.icons.R.drawable.lumen_ic_edit, R.string.menu_rename,
                () -> pickName(k.title, name -> edit(l -> l.rename(id, name)))).tag("folder:rename"));
        it.add(item(org.lumen.icons.R.drawable.lumen_ic_delete, R.string.menu_delete_folder,
                () -> edit(l -> l.deleteFolder(id, mContent.data().dockTokens()))).tag("folder:delete"));
        mPanel.open(k.title, null, it);
    }

    /** Into which folder: the folders there are, then a new one. */
    private void pickFolder(Card app) {
        ArrayList<ListPanel.Item> it = new ArrayList<>();
        HomeLayout now = mApp.layout().current();
        for (HomeLayout.Folder f : now.folders) {
            final String id = f.id;
            it.add(ListPanel.Item.action(org.lumen.icons.R.drawable.lumen_ic_folder, f.name, () -> {
                mPanel.close();
                edit(l -> l.moveToFolder(app.pkg, id));
            }).tag("pick:" + id));
        }
        if (now.folders.size() < HomeLayout.MAX_FOLDERS) {
            it.add(ListPanel.Item.action(mActivity, org.lumen.icons.R.drawable.lumen_ic_new_folder, R.string.folder_new,
                    () -> pickName(null, name -> edit(l -> l.newFolder(name, app.pkg, mContent.data().dockTokens()) != null))).tag("pick:new"));
        }
        mPanel.push(mActivity.getString(R.string.menu_to_folder), app.title, it);
    }

    /** A folder name: one of the usual ones with one press, or typed with the keyboard. {@code current} is null for a new folder. */
    private void pickName(String current, Consumer<String> done) {
        ArrayList<ListPanel.Item> it = new ArrayList<>();
        for (int i = 0; i < FOLDER_NAMES.length; i++) {
            final String name = mActivity.getString(FOLDER_NAMES[i]);
            it.add(ListPanel.Item.action(org.lumen.icons.R.drawable.lumen_ic_folder, name, () -> {
                mPanel.close();
                done.accept(name);
            }).kind(ListPanel.CHECK).on(name.equals(current)).tag("name:" + i));
        }
        it.add(ListPanel.Item.action(mActivity, org.lumen.icons.R.drawable.lumen_ic_keyboard, R.string.folder_own_name,
                () -> typeName(current, done)).tag("name:own"));
        mPanel.push(nameTitle(current), null, it);
    }

    private void typeName(String current, Consumer<String> done) {
        EditText field = new EditText(mActivity);
        field.setSingleLine(true);
        field.setText(current == null ? "" : current);
        field.setSelectAllOnFocus(true);
        field.setImeOptions(EditorInfo.IME_ACTION_DONE);
        Runnable save = () -> {
            String n = field.getText().toString().trim();
            if (n.isEmpty()) return;
            mPanel.close();
            done.accept(n);
        };
        field.setOnEditorActionListener((v, action, ev) -> {
            save.run();
            return true;
        });
        ArrayList<ListPanel.Item> it = new ArrayList<>();
        it.add(ListPanel.Item.action(mActivity, org.lumen.icons.R.drawable.lumen_ic_check, R.string.folder_save, save));
        mPanel.pushEditor(nameTitle(current), null, field, it);
    }

    private String nameTitle(String current) {
        return mActivity.getString(current == null ? R.string.folder_new : R.string.menu_rename);
    }

    // ------------------------------------------------------------------ a begun series, the update

    public void begun(Card k) {
        ArrayList<ListPanel.Item> it = new ArrayList<>();
        it.add(item(R.drawable.ic_play, R.string.menu_open, () -> Launch.open(mActivity, k)).tag("cont:open"));
        it.add(item(R.drawable.ic_close, R.string.menu_remove_continue, () -> mRemove.accept(k)).tag("cont:remove"));
        it.add(item(R.drawable.ic_info, R.string.menu_app_info, () -> Launch.appInfo(mActivity, k.pkg)));
        mPanel.open(k.title, k.appLabel, it);
    }

    /** Held OK on the update chip: open the update screen, or hide the chip until the next version. */
    public void update() {
        final UpdateOffer o = mUpdate.offer();
        ArrayList<ListPanel.Item> it = new ArrayList<>();
        it.add(item(R.drawable.ic_update, R.string.menu_open, () -> ProjectorBridge.openUpdater(mActivity)).tag("update:open"));
        it.add(item(R.drawable.ic_eye_off, R.string.update_hide, () -> mUpdate.hide(o)).tag("update:hide"));
        mPanel.open(mUpdate.text(), mActivity.getString(R.string.update_chip_sub), it);
    }
}
