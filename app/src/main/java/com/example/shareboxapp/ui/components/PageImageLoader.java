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

        Photo(String url, Bitmap bitmap) {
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
        else decode(target, source, null, true);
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
        boolean same = source.equals(target.getTag());
        target.setTag(source);
        Photo photo = path == null ? null : PHOTOS.get(path);
        if (photo != null && photo.url.equals(source)) {
            target.setImageBitmap(photo.bitmap);
            return;
        }
        if (same && target.getDrawable() != null) return;
        target.setImageDrawable(null);
        decode(target, source, path, false);
    }

    public static void load(ImageView target, String source, int fallback) {
        target.setTag(source);
        target.setImageResource(fallback);
        if (source == null || source.isEmpty()) return;
        decode(target, source, null, false);
    }

    private static void decode(ImageView target, String source, String path, boolean avatar) {
        int generation = avatarGeneration;
        Context ctx = target.getContext().getApplicationContext();
        IMAGES.execute(() -> {
            Bitmap result = null;
            try {
                Uri uri = Uri.parse(source);
                if ("https".equals(uri.getScheme())) {
                    byte[] image = StorageApi.downloadImage(source);
                    if (image != null) {
                        BitmapFactory.Options options = new BitmapFactory.Options();
                        options.inJustDecodeBounds = true;
                        BitmapFactory.decodeByteArray(image, 0, image.length, options);
                        options.inSampleSize = Math.max(1, Math.max(options.outWidth, options.outHeight) / 1000);
                        options.inJustDecodeBounds = false;
                        result = BitmapFactory.decodeByteArray(image, 0, image.length, options);
                    }
                } else if (Build.VERSION.SDK_INT >= 28) {
                    result = ImageDecoder.decodeBitmap(
                        ImageDecoder.createSource(ctx.getContentResolver(), uri),
                        (decoder, info, d) -> {
                            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                            decoder.setTargetSampleSize(Math.max(1,
                                Math.max(info.getSize().getWidth(), info.getSize().getHeight()) / 1000));
                        });
                } else {
                    BitmapFactory.Options options = new BitmapFactory.Options();
                    options.inSampleSize = 2;
                    try (InputStream in = ctx.getContentResolver().openInputStream(uri)) {
                        result = BitmapFactory.decodeStream(in, null, options);
                    }
                }
            } catch (Exception ignored) { /* Giữ ảnh minh họa mặc định khi URI không truy cập được */ }
            if (avatar && result != null) {
                int size = Math.min(256, Math.min(result.getWidth(), result.getHeight()));
                result = android.media.ThumbnailUtils.extractThumbnail(result, size, size);
            }
            final Bitmap bitmap = result;
            if (bitmap != null && path != null && path.equals(StorageApi.cachedGalleryPath(source))) {
                PHOTOS.put(path, new Photo(source, bitmap));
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
}