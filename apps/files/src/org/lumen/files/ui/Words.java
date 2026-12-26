// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.ui;

import android.content.Context;
import android.text.format.DateFormat;

import org.lumen.files.R;
import org.lumen.files.model.Category;
import org.lumen.files.model.Kind;
import org.lumen.files.model.NameProblem;
import org.lumen.files.model.Names;
import org.lumen.files.model.Outcome;
import org.lumen.files.model.Sizes;
import org.lumen.files.model.Sort;
import org.lumen.files.net.SmbException;

import java.util.Date;
import java.util.Locale;

/** What Files says of a file, a place and an error in the language of the user, and the icons that go with it. */
final class Words {
    private final Context c;

    Words(Context c) {
        this.c = c;
    }

    String size(long bytes) {
        return Sizes.format(bytes, c.getString(R.string.files_units).split("\\|"), Locale.getDefault());
    }

    String date(long time) {
        return DateFormat.getMediumDateFormat(c).format(new Date(time));
    }

    String dateAndTime(long time) {
        return date(time) + " " + DateFormat.getTimeFormat(c).format(new Date(time));
    }

    static int icon(Kind k) {
        switch (k) {
            case FOLDER: return R.drawable.lumen_ic_folder;
            case VIDEO: return R.drawable.lumen_ic_movie;
            case MUSIC: return R.drawable.lumen_ic_music;
            case PHOTO: return R.drawable.lumen_ic_photo;
            case APK: return R.drawable.lumen_ic_apk;
            case ARCHIVE: return R.drawable.lumen_ic_archive;
            case DOCUMENT: return R.drawable.lumen_ic_document;
            default: return R.drawable.lumen_ic_file;
        }
    }

    String kind(Kind k) {
        switch (k) {
            case FOLDER: return c.getString(R.string.kind_folder);
            case VIDEO: return c.getString(R.string.kind_video);
            case MUSIC: return c.getString(R.string.kind_music);
            case PHOTO: return c.getString(R.string.kind_photo);
            case APK: return c.getString(R.string.kind_apk);
            case ARCHIVE: return c.getString(R.string.kind_archive);
            case DOCUMENT: return c.getString(R.string.kind_document);
            default: return c.getString(R.string.kind_other);
        }
    }

    String category(Category k) {
        switch (k) {
            case VIDEO: return c.getString(R.string.cat_video);
            case MUSIC: return c.getString(R.string.cat_music);
            case PHOTO: return c.getString(R.string.cat_photo);
            case APK: return c.getString(R.string.cat_apk);
            default: return c.getString(R.string.cat_archive);
        }
    }

    String sort(Sort s) {
        return c.getString(s == Sort.DATE ? R.string.files_sort_date : s == Sort.SIZE ? R.string.files_sort_size : R.string.files_sort_name);
    }

    /** Why a name cannot be taken. */
    String problem(NameProblem p) {
        switch (p) {
            case EMPTY: return c.getString(R.string.files_name_empty);
            case TOO_LONG: return c.getString(R.string.files_name_long);
            case TAKEN: return c.getString(R.string.files_name_taken);
            default: return c.getString(R.string.files_name_bad, Names.badShown());
        }
    }

    /** Why a job did not do what it should. */
    String failure(Outcome o) {
        switch (o) {
            case CANCELLED: return c.getString(R.string.files_cancelled);
            case NO_SPACE: return c.getString(R.string.files_no_space);
            case INTO_ITSELF: return c.getString(R.string.files_into_itself);
            case READ_ONLY: return c.getString(R.string.files_read_only);
            case UNSAFE: return c.getString(R.string.files_unsafe);
            default: return c.getString(R.string.files_failed, "");
        }
    }

    /** Why a place cannot be read. */
    String error(Throwable e) {
        if (e instanceof SmbException) {
            switch (((SmbException) e).kind) {
                case SmbException.LOGON: return c.getString(R.string.net_err_logon);
                case SmbException.DENIED: return c.getString(R.string.net_err_denied);
                case SmbException.NO_SHARE: return c.getString(R.string.net_err_share);
                case SmbException.UNREACHABLE: return c.getString(R.string.net_err_unreachable);
                case SmbException.ENCRYPTION: return c.getString(R.string.net_err_encrypt);
                default:
            }
        }
        String m = e.getMessage();
        return c.getString(R.string.net_err_other, m == null ? e.getClass().getSimpleName() : m);
    }
}
