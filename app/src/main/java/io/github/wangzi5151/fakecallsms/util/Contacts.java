package io.github.wangzi5151.fakecallsms.util;

import android.Manifest;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.ContactsContract;

/** 联系人查询：根据号码反查显示名，让模拟来电更真实。 */
public final class Contacts {

    private Contacts() {
    }

    public static String lookupName(Context ctx, String number) {
        if (number == null || number.trim().isEmpty()) {
            return null;
        }
        if (!Perm.has(ctx, Manifest.permission.READ_CONTACTS)) {
            return null;
        }
        Uri uri = ContactsContract.PhoneLookup.CONTENT_FILTER_URI.buildUpon()
                .appendPath(number.trim())
                .build();
        Cursor cur = null;
        try {
            cur = ctx.getContentResolver().query(
                    uri,
                    new String[]{ContactsContract.PhoneLookup.DISPLAY_NAME},
                    null, null, null);
            if (cur != null && cur.moveToFirst()) {
                String name = cur.getString(0);
                if (name != null && !name.isEmpty()) {
                    return name;
                }
            }
        } catch (RuntimeException e) {
            // 联系人查询失败不影响来电
        } finally {
            if (cur != null) {
                cur.close();
            }
        }
        return null;
    }
}
