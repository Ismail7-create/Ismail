package com.ismail.mandoub;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.net.Uri;

import androidx.exifinterface.media.ExifInterface;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Random;

/**
 * Reading a picked image and writing a photo into the app's private folder.
 *
 * A stored photo is a strip: one line of a printed sheet, cut to the width of
 * the sheet, at most 1600 px on its longest side and JPEG 80.
 */
final class PhotoStore {

    private PhotoStore() {
    }

    /** Decodes the image, turned upright, no bigger than maxSide on its longest side. */
    static Bitmap load(ContentResolver cr, Uri uri, int maxSide) throws Exception {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        InputStream in = cr.openInputStream(uri);
        try {
            BitmapFactory.decodeStream(in, null, bounds);
        } finally {
            close(in);
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw new Exception("not an image");

        int sample = 1;
        while (bounds.outWidth / (sample * 2) >= maxSide && bounds.outHeight / (sample * 2) >= maxSide) {
            sample *= 2;
        }

        int orientation = ExifInterface.ORIENTATION_NORMAL;
        in = cr.openInputStream(uri);
        try {
            orientation = new ExifInterface(in)
                    .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
        } catch (Exception ignored) {
        } finally {
            close(in);
        }

        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        in = cr.openInputStream(uri);
        Bitmap bmp;
        try {
            bmp = BitmapFactory.decodeStream(in, null, opts);
        } finally {
            close(in);
        }
        if (bmp == null) throw new Exception("could not read the image");

        int rot = 0;
        if (orientation == ExifInterface.ORIENTATION_ROTATE_90) rot = 90;
        else if (orientation == ExifInterface.ORIENTATION_ROTATE_180) rot = 180;
        else if (orientation == ExifInterface.ORIENTATION_ROTATE_270) rot = 270;
        if (rot == 0) return bmp;

        Matrix m = new Matrix();
        m.postRotate(rot);
        Bitmap upright = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);
        if (upright != bmp) bmp.recycle();
        return upright;
    }

    /** Shrinks to maxSide if needed and writes it as JPEG. Returns the file name. */
    static String saveJpeg(Bitmap bmp, File dir, int maxSide, int quality) throws Exception {
        int w = bmp.getWidth(), h = bmp.getHeight();
        Bitmap out = bmp;
        if (w > maxSide || h > maxSide) {
            float scale = Math.min((float) maxSide / w, (float) maxSide / h);
            out = Bitmap.createScaledBitmap(bmp, Math.max(1, Math.round(w * scale)),
                    Math.max(1, Math.round(h * scale)), true);
        }
        String name = "p" + Long.toString(System.currentTimeMillis(), 36)
                + Integer.toString(new Random().nextInt(1296), 36) + ".jpg";
        File dest = new File(dir, name);
        OutputStream os = new FileOutputStream(dest);
        try {
            out.compress(Bitmap.CompressFormat.JPEG, quality, os);
        } finally {
            close(os);
        }
        if (out != bmp) out.recycle();
        if (dest.length() == 0) {
            dest.delete();
            throw new Exception("empty photo");
        }
        return name;
    }

    private static void close(java.io.Closeable c) {
        if (c != null) {
            try {
                c.close();
            } catch (Exception ignored) {
            }
        }
    }
}
