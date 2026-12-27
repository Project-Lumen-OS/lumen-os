// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.ui;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.os.Looper;

import androidx.test.platform.app.InstrumentationRegistry;

import java.io.File;
import java.util.concurrent.CountDownLatch;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.files.R;
import org.lumen.files.model.Category;
import org.lumen.files.model.Outcome;
import org.lumen.files.model.Upnp;
import org.lumen.files.net.NetServers;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.testkit.PrefsDisk;
import org.lumen.testkit.RealFocus;
import org.lumen.testkit.Recorded;
import org.lumen.ui.LumenTheme;
import org.lumen.ui.ThemeMode;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowToast;
import org.robolectric.util.ReflectionHelpers;

/**
 * Walks with the remote through every page of Files. What a key moves, opens and says, and what lies on the drives afterwards, stands in
 * test/recorded, one file for each walk.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class, RealFocus.class, FilesOnScreen.Servers.class})
public final class FilesWalkTest {
    private final Recorded recorded = new Recorded("apps/files/test/recorded");
    private FilesOnScreen files;

    @Before public void aProjector() throws Exception {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
        files = new FilesOnScreen();
        File home = files.home, usb = files.usb;
        files.file(home, "Download/app.apk", 50).file(home, "Download/notes.txt", 2_000).file(home, "Movies/one.mkv", 5_000).file(home, "Movies/two.mp4", 3_000)
                .file(home, "a.txt", 10).file(home, "b.jpg", 20).file(home, "c.mp3", 30)
                .file(usb, "Photos/p1.jpg", 100).file(usb, "Photos/p2.jpg", 200).file(usb, "pack.zip", FilesOnScreen.zip("in/x.txt", "y.txt")).file(usb, "film.mkv", 9_000);
        files.usb(true);
    }

    @After public void close() { files.close(); }

    /** The rows of a folder, a folder in it and back, the strip of places, and the three buttons at the top. */
    @Test public void aFolderAndTheStrip() throws Exception {
        files.open(new Intent());
        files.press("left right down ok down down back up up right down up right right left left left left up right ok right down up up left left down down");
        files.press("@Download down back up right ok down ok back back back");
        recorded.same("folders.txt", files.walk());
    }

    /** What OK opens, by the kind of the file, and how the rows are ordered. */
    @Test public void whatAFileOpens() throws Exception {
        files.open(new Intent());
        files.press("@Movies @two.mp4 back @b.jpg @c.mp3 @a.txt back @Download @app.apk back up right ok @film.mkv @pack.zip back");
        files.press("up up right ok down down ok right right up right ok down down back");
        recorded.same("open.txt", files.walk());
    }

    /** "Open with": an app once, an app for good, and that it is forgotten again. */
    @Test public void openWith() throws Exception {
        files.open(new Intent().putExtra(FilesActivity.EXTRA_PATH, files.home + "/Download"));
        files.press("@notes.txt @Editor @files_open_once ok @Reader @files_open_always ok hold @files_open_with @files_open_forget ok back back");
        recorded.same("openwith.txt", files.walk());
    }

    /** The panel of a row: details, a new name, a name that is taken, a folder that is deleted. */
    @Test public void theActionsOfARow() throws Exception {
        files.open(new Intent());
        files.press("hold up left right @files_details back menu @files_rename").type("Pictures").press("@save hold @files_rename").type("Movies").press("@save").type("a/b").press("@save @files_cancel");
        files.press("hold @files_delete ok hold @files_delete right ok").drives();
        files.press("@files_internal").press("@a.txt back menu @files_rename").type("").press("@save back back");
        recorded.same("actions.txt", files.walk());
    }

    /** What the file of an app says of itself, before and after it is installed. */
    @Test public void theDetailsOfAnApp() throws Exception {
        files.apk(new File(files.home, "Download/app.apk"), "org.test.new", "New app", "2.1").open(new Intent().putExtra(FilesActivity.EXTRA_PATH, files.home + "/Download"));
        files.press("hold @files_details back").apk(new File(files.home, "Download/app.apk"), "org.test.player", "Player", "3").press("hold @files_details back");
        recorded.same("app.txt", files.walk());
    }

    /** Several rows at once: copied to the other drive, moved there, and what BACK takes back. */
    @Test public void copyAndMove() throws Exception {
        files.open(new Intent());
        files.press("#a.txt hold @files_select down ok down ok ok #files_copy ok #files_internal right ok #files_paste ok").drives();
        files.press("#USB left ok #Movies hold @files_move back hold @files_move ok #files_internal right ok #files_paste ok").drives();
        files.press("#pack.zip hold @files_select #files_select_all ok #files_unselect ok #film.mkv hold @files_select #files_delete ok right ok").drives();
        files.press("#pack.zip hold @files_copy #files_cancel ok back");
        recorded.same("copy.txt", files.walk());
    }

    /** Files is closed while it still copies: the end of the copy finds nobody, and Files does not break over it. */
    @Test public void aJobThatOutlivesTheScreen() throws Exception {
        files.open(new Intent());
        Jobs jobs = ReflectionHelpers.getField(files.get(), "mJobs");
        CountDownLatch works = new CountDownLatch(1), ends = new CountDownLatch(1);
        Thread[] worker = new Thread[1];
        jobs.run(R.string.files_deleting, stop -> {
            worker[0] = Thread.currentThread();
            works.countDown();
            until(ends);
            return new Jobs.End(Outcome.DONE, null, "copied");
        });
        until(works);
        files.screen.pause().stop().destroy();
        ends.countDown();
        worker[0].join();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(ShadowToast.getLatestToast()).isNull();
    }

    private static void until(CountDownLatch l) {
        while (true) {
            try {
                l.await();
                return;
            } catch (InterruptedException e) {
                // the screen lets go of its threads, but a copy does not end in the middle of a block
            }
        }
    }

    /** A new folder, an archive that is unpacked beside itself, and a search in the folder and over all drives. */
    @Test public void newFolderUnpackAndSearch() throws Exception {
        files.open(new Intent().putExtra(FilesActivity.EXTRA_PATH, files.usb.getPath()));
        files.press("up up right right ok").type("Photos").press("@files_create").type("New").press("@files_create");
        files.press("@pack.zip ok").drives();
        files.press("@files_search").type("p1").press("@files_search @p1.jpg hold @files_select back back");
        files.press("@files_search").type("nothing").press("@files_search back up right ok @files_search").type("o").press("@files_search back back");
        recorded.same("search.txt", files.walk());
    }

    /** The files of one kind over all drives. */
    @Test public void theKinds() throws Exception {
        files.open(new Intent().putExtra(FilesActivity.EXTRA_CATEGORY, Category.VIDEO.name()));
        files.press("up right ok up right ok @p1.jpg up up right ok up right ok down hold @files_unpack right ok back");
        recorded.same("kinds.txt", files.walk());
    }

    /** The drive goes away while it is on screen, and comes back while the strip has the focus. */
    @Test public void aDriveThatIsPulledOut() throws Exception {
        files.open(new Intent().putExtra(FilesActivity.EXTRA_PATH, files.usb + "/Photos"));
        files.press("hold @files_copy").usb(false).happens("the drive is pulled out");
        files.press("up").usb(true).happens("the drive is back").press("right ok");
        LumenTheme.setMode(files.app, ThemeMode.DARK);
        files.happens("the dark theme");
        files.screen.newIntent(new Intent().putExtra(FilesActivity.EXTRA_PATH, files.home + "/Movies"));
        files.happens("Lumen Home opens another folder").press("back back");
        recorded.same("drive.txt", files.walk());
    }

    /** The drive is pulled out while a film from it plays: Files hears of it when it comes back, and does not lead to files that are gone. */
    @Test public void aDriveThatIsPulledOutBehindTheFilm() throws Exception {
        files.open(new Intent().putExtra(FilesActivity.EXTRA_PATH, files.usb + "/Photos"));
        files.screen.pause().stop();
        files.usb(false).pass(100);
        files.screen.restart().resume();
        files.happens("back from the film");
        String after = files.walk().substring(files.walk().indexOf("(back from the film)"));
        assertThat(after).contains("says files_drive_removed");
        assertThat(after).contains("path: files_internal");
    }

    /** The servers: a saved one, a media server, one that does not answer. */
    @Test public void theNetwork() throws Exception {
        NetServers.Server s = NetServers.create();
        s.id = "nas";
        s.name = "Basement";
        s.host = "127.0.0.1";
        s.port = 1;
        s.password = "";
        NetServers.save(files.app, s);
        Upnp.Device tv = new Upnp.Device();
        tv.name = "Media";
        tv.udn = "uuid:1";
        tv.control = "http://127.0.0.1:1/control";
        FilesOnScreen.Servers.FOUND.add(tv);
        files.open(new Intent()).press("up right right ok ok back menu @net_edit back @Media back @net_add").type("127.0.0.1:1").press("@net_connect");
        files.press("@files_cancel #Basement hold back menu @files_delete right ok back");
        recorded.same("network.txt", files.walk());
    }

    /** The disk does not take the end of a server, so it comes back with the next start. The user hears of it. */
    @Test public void aServerThatStaysIsNotSaidToBeGone() throws Exception {
        NetServers.Server s = NetServers.create();
        s.name = "Basement";
        s.host = "127.0.0.1";
        s.password = "";
        NetServers.save(files.app, s);
        files.open(new Intent()).press("up right right ok menu");
        PrefsDisk disk = new PrefsDisk(files.app).refuses();
        files.press("@files_delete right ok");
        disk.accepts();
        assertThat(files.walk()).contains("says net_not_deleted");
    }

    /** From right to left. */
    @Test public void inARightToLeftLanguage() throws Exception {
        files.app.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        RuntimeEnvironment.setQualifiers("+ar-ldrtl");
        files.open(new Intent());
        files.press("up left ok down hold down ok up up up left right right down menu back");
        recorded.same("rtl.txt", files.walk());
    }
}
