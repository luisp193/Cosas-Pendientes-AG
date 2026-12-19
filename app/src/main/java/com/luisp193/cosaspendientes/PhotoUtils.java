package com.luisp193.cosaspendientes;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;

public final class PhotoUtils {
    private static final String PHOTOS_DIR = "task_photos";
    private static final int MAX_DIMENSION = 1280;
    private static final int JPEG_QUALITY = 82;

    private PhotoUtils() {}

    public static File getPhotosDir(Context context) {
        File dir = new File(context.getFilesDir(), PHOTOS_DIR);
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    public static File createTempPhotoFile(Context context) {
        return new File(getPhotosDir(context), "task_" + UUID.randomUUID() + ".jpg");
    }

    public static String saveResizedFromUri(Context context, Uri sourceUri) {
        Bitmap bitmap = decodeSampledBitmap(context, sourceUri, MAX_DIMENSION);
        if (bitmap == null) {
            return null;
        }
        bitmap = applyExifRotation(context, sourceUri, bitmap);
        return saveBitmap(context, bitmap);
    }

    public static String saveBitmap(Context context, Bitmap bitmap) {
        if (bitmap == null) {
            return null;
        }
        File outFile = createTempPhotoFile(context);
        try (FileOutputStream fos = new FileOutputStream(outFile)) {
            bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, fos);
            fos.flush();
            return outFile.getAbsolutePath();
        } catch (IOException e) {
            deletePhotoFile(outFile.getAbsolutePath());
            return null;
        } finally {
            bitmap.recycle();
        }
    }

    public static Bitmap loadBitmapFromPath(String path, int maxDim) {
        if (path == null || path.isEmpty()) {
            return null;
        }
        File file = new File(path);
        if (!file.exists()) {
            return null;
        }

        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, bounds);

        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDim);
        return BitmapFactory.decodeFile(path, opts);
    }

    public static void deletePhotoFile(String path) {
        if (path == null || path.isEmpty()) {
            return;
        }
        File file = new File(path);
        if (file.exists()) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    private static Bitmap applyExifRotation(Context context, Uri uri, Bitmap bitmap) {
        int rotationDegrees = 0;
        try (InputStream is = context.getContentResolver().openInputStream(uri)) {
            if (is != null) {
                ExifInterface exif = new ExifInterface(is);
                int orientation = exif.getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                );
                if (orientation == ExifInterface.ORIENTATION_ROTATE_90) {
                    rotationDegrees = 90;
                } else if (orientation == ExifInterface.ORIENTATION_ROTATE_180) {
                    rotationDegrees = 180;
                } else if (orientation == ExifInterface.ORIENTATION_ROTATE_270) {
                    rotationDegrees = 270;
                }
            }
        } catch (IOException ignored) {
        }

        if (rotationDegrees == 0) {
            return bitmap;
        }
        Matrix matrix = new Matrix();
        matrix.postRotate(rotationDegrees);
        Bitmap rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
        if (rotated != bitmap) {
            bitmap.recycle();
        }
        return rotated;
    }

    private static Bitmap decodeSampledBitmap(Context context, Uri uri, int maxDim) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream is = context.getContentResolver().openInputStream(uri)) {
            if (is == null) {
                return null;
            }
            BitmapFactory.decodeStream(is, null, bounds);
        } catch (IOException e) {
            return null;
        }

        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDim);
        try (InputStream is = context.getContentResolver().openInputStream(uri)) {
            if (is == null) {
                return null;
            }
            return BitmapFactory.decodeStream(is, null, opts);
        } catch (IOException e) {
            return null;
        }
    }

    private static int calculateInSampleSize(int width, int height, int maxDim) {
        int inSampleSize = 1;
        if (width > maxDim || height > maxDim) {
            int halfWidth = width / 2;
            int halfHeight = height / 2;
            while ((halfWidth / inSampleSize) >= maxDim || (halfHeight / inSampleSize) >= maxDim) {
                inSampleSize *= 2;
            }
        }
        return inSampleSize;
    }
}
