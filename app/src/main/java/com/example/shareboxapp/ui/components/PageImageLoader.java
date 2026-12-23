package com.example.shareboxapp.ui.components;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.Build;
import android.widget.ImageView;
import com.example.shareboxapp.R;
import com.example.shareboxapp.data.Models.Art;
import com.example.shareboxapp.data.Models.Product;
import com.example.shareboxapp.data.supabase.api.StorageApi;
import java.io.InputStream;
import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Comparator;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class PageImageLoader {
    private static final ExecutorService IMAGES = Executors.newFixedThreadPool(2);

    private PageImageLoader() {}

    public static int artId(Art a) {
        switch (a) {
            case DRILL: return R.drawable.drill_art;
            case LAPTOP: return R.drawable.laptop_art;
            case CHAIR: return R.drawable.chair_art;
            case SPEAKER: return R.drawable.speaker_art;
            case BOOK: return R.drawable.book_art;
            case BIKE: return R.drawable.sb_ic_explore;
            default: return R.drawable.camera_art;
        }
    }

    public static int artBg(Art a) {
        switch (a) {
            case DRILL: return 0xffe2f4ec;
            case LAPTOP: return 0xffdbe5fc;
            case SPEAKER: return 0xffe9eefe;
            case CHAIR:
            case BIKE: return 0xffe7ebf6;
            default: return 0xfffef1db;
        }
    }

    public static String cover(Product p) {
        return p.images.isEmpty() ? null : p.images.get(0);
    }

    public static int pictureCount(Product product) {
        return Math.max(1, product.images.size());
    }

    private static final class Photo {
        final String url;
        final Bitmap bitmap;
        final int size;

        Photo(String url, Bitmap bitmap, int size) {
            this.size = size;
            this.url = url;
            this.bitmap = bitmap;
        }
    }

    private static final android.util.LruCache<String, Photo> PHOTOS =
            new android.util.LruCache<String, Photo>(16 * 1024 * 1024) {
                @Override protected int sizeOf(String path, Photo photo) {
                    return photo.bitmap.getAllocationByteCount();
                }
            };

    private static final android.util.LruCache<String, Bitmap> AVATARS =
            new android.util.LruCache<>(32);
    private static int avatarGeneration;

    public static void keepSelection(String selection, String uploaded) {
        Bitmap preview = AVATARS.remove(selection);
        if (preview != null && uploaded != null) AVATARS.put(uploaded, preview);
    }

    public static void forgetAvatar(String source) {
        if (source != null) {
            avatarGeneration++;
            AVATARS.remove(source);
        }
    }

    public static void loadAvatar(ImageView target, String source) {
        target.setTag(source);
        Bitmap cached = AVATARS.get(source);
        if (cached != null) target.setImageBitmap(cached);
        else {
            // Keep the initials underneath visible while the public avatar loads from disk or network.
            target.setImageDrawable(null);
            decode(target, source, null, true);
        }
    }

    public static void loadProduct(ImageView target, String source, Art art) {
        boolean empty = source == null || source.isEmpty();
        int pad = empty ? target.getResources().getDimensionPixelSize(R.dimen.sb_product_fallback_padding) : 0;
        target.setPadding(pad, pad, pad, pad);
        target.setScaleType(empty ? ImageView.ScaleType.FIT_CENTER : ImageView.ScaleType.CENTER_CROP);
        if (empty) {
            target.setTag(null);
            target.setBackgroundColor(artBg(art));
            target.setImageResource(artId(art));
            return;
        }
        target.setBackground(null);
        String path = StorageApi.cachedGalleryPath(source);
        target.setTag(source);
        Photo photo = path == null ? null : PHOTOS.get(path);
        if (photo != null && photo.url.equals(source)) target.setImageBitmap(photo.bitmap);
        else target.setImageResource(R.drawable.sb_image_loading);
        decode(target, source, path, false);
    }

    public static void load(ImageView target, String source, int fallback) {
        target.setTag(source);
        target.setImageResource(source != null && source.startsWith("https://") ? R.drawable.sb_image_loading : fallback);
        if (source == null || source.isEmpty()) return;
        decode(target, source, null, false);
    }

    private static void decode(ImageView target, String source, String path, boolean avatar) {
        target.post(() -> {
            if (!source.equals(target.getTag())) return;
            if (avatar) {
                Bitmap ready = AVATARS.get(source);
                if (ready != null) {
                    target.setImageBitmap(ready);
                    return;
                }
            }
            int size = Math.max(target.getWidth(), target.getHeight());
            if (size < 2) size = avatar ? 192 : target.getResources().getDisplayMetrics().widthPixels;
            int limit = avatar ? 256 : Math.min(1600, size);
            Photo cached = path == null ? null : PHOTOS.get(path);
            if (cached != null && cached.url.equals(source) && cached.size >= limit) {
                target.setImageBitmap(cached.bitmap);
                return;
            }
            decodeSized(target, source, path, avatar, limit);
        });
    }

    private static void decodeSized(ImageView target, String source, String path, boolean avatar, int limit) {
        int generation = avatarGeneration;
        Context ctx = target.getContext().getApplicationContext();
        IMAGES.execute(() -> {
            Bitmap result = null;
            try {
                Uri uri = Uri.parse(source);
                if ("https".equals(uri.getScheme())) {
                    byte[] image = cachedBytes(ctx, source, path);
                    if (image != null) {
                        BitmapFactory.Options options = new BitmapFactory.Options();
                        options.inJustDecodeBounds = true;
                        BitmapFactory.decodeByteArray(image, 0, image.length, options);
                        int longest = Math.max(options.outWidth, options.outHeight);
                        options.inSampleSize = Math.max(1, Integer.highestOneBit(longest / limit));
                        options.inJustDecodeBounds = false;
                        result = BitmapFactory.decodeByteArray(image, 0, image.length, options);
                    }
                } else if (Build.VERSION.SDK_INT >= 28) {
                    result = ImageDecoder.decodeBitmap(
                        ImageDecoder.createSource(ctx.getContentResolver(), uri),
                        (decoder, info, d) -> {
                            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                            decoder.setTargetSampleSize(Math.max(1,
                                Math.max(info.getSize().getWidth(), info.getSize().getHeight()) / limit));
                        });
                } else {
                    BitmapFactory.Options options = new BitmapFactory.Options();
                    options.inSampleSize = 2;
                    try (InputStream in = ctx.getContentResolver().openInputStream(uri)) {
                        result = BitmapFactory.decodeStream(in, null, options);
                    }
                }
            } catch (Exception ignored) { /* Giữ ảnh minh họa mặc định khi URI không truy cập được */ }
            if (result != null && !avatar) {
                float scale = (float)limit / Math.max(result.getWidth(), result.getHeight());
                if (scale < 1) result = Bitmap.createScaledBitmap(result,
                        Math.max(1, Math.round(result.getWidth()*scale)),
                        Math.max(1, Math.round(result.getHeight()*scale)), true);
            }
            if (avatar && result != null) {
                int size = Math.min(256, Math.min(result.getWidth(), result.getHeight()));
                result = android.media.ThumbnailUtils.extractThumbnail(result, size, size);
            }
            final Bitmap bitmap = result;
            if (bitmap != null && path != null && path.equals(StorageApi.cachedGalleryPath(source))) {
                synchronized (PHOTOS) {
                    Photo current = PHOTOS.get(path);
                    if (current == null || !current.url.equals(source) || current.size < limit)
                        PHOTOS.put(path, new Photo(source, bitmap, limit));
                }
            }
            target.post(() -> {
                if (avatar && generation != avatarGeneration) return;
                if (bitmap != null && source.equals(target.getTag())) {
                    if (avatar) AVATARS.put(source, bitmap);
                    target.setImageBitmap(bitmap);
                }
            });
        });
    }

    // Only reuse signed media after the Storage layer confirms the current URL.
    private static byte[] cachedBytes(Context ctx, String source, String path) throws Exception {
        if (path == null && !Uri.parse(source).getPath().startsWith("/storage/v1/object/public/"))
            return StorageApi.downloadImage(source);
        if (path != null && !path.equals(StorageApi.cachedGalleryPath(source))) return null;
        File dir = new File(ctx.getCacheDir(), "sharebox-images");
        String key = okio.ByteString.encodeUtf8(source).sha256().hex();
        File entry = new File(dir, key);
        long now = System.currentTimeMillis();
        if (entry.isFile() && entry.length() > 0 && entry.length() <= 8000000
                && now - entry.lastModified() < 3600000L) {
            try { return Files.readAllBytes(entry.toPath()); }
            catch (java.io.IOException evicted) { /* Android can reclaim the cache. */ }
        }
        byte[] bytes = StorageApi.downloadImage(source);
        if (bytes == null) return null;
        synchronized (PageImageLoader.class) {
            try {
                if (!dir.isDirectory() && !dir.mkdirs()) return bytes;
                File temp = File.createTempFile("img", ".part", dir);
                try {
                    Files.write(temp.toPath(), bytes);
                    Files.move(temp.toPath(), entry.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE);
                } finally { temp.delete(); }
                File[] files = dir.listFiles();
                if (files != null) {
                    Arrays.sort(files, Comparator.comparingLong(File::lastModified).reversed());
                    long used = 0;
                    for (File f : files) {
                        used += f.length();
                        if (used > 48L*1024*1024 || now - f.lastModified() >= 3600000L) f.delete();
                    }
                }
            } catch (java.io.IOException ignored) { /* Cache writes are optional. */ }
        }
        return bytes;
    }
}
