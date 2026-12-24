package com.example.shareboxapp.ui.messaging;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.graphics.BitmapFactory;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.net.Uri;
import androidx.core.content.ContextCompat;

import com.example.shareboxapp.data.supabase.SupabaseDataRepository.ChatImageSource;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.ChatImageUpload;
import com.example.shareboxapp.data.supabase.api.ApiFailure;
import com.example.shareboxapp.data.supabase.api.StorageApi;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** A bounded copy outside backups, retained through transient picker and network failures. */
public final class BoxChatDraftImage implements ChatImageSource {
    /** One-shot JPEG for a local image. No chat upload or persistent draft. */
    public static byte[] classificationJpeg(Context context, Uri uri) throws IOException {
        String draft = UUID.randomUUID().toString();
        try {
            BoxChatDraftImage image = new BoxChatDraftImage(context, draft, 0, uri);
            return Files.readAllBytes(image.copyIfNeeded(512, 70).toPath());
        } finally {
            clearFolder(folder(context, draft));
        }
    }

    private static final long RETENTION = TimeUnit.HOURS.toMillis(2);
    private static final String CACHE_NAME = "box-chat-drafts";
    private static final ExecutorService IMPORTS = Executors.newSingleThreadExecutor();
    private static final Map<String, Set<String>> READ_GRANTS = new HashMap<>();
    private final ContentResolver resolver;
    private final Uri source;
    private final File destination;

    BoxChatDraftImage(Context context, String draft, int position, Uri source) {
        if (position < 0 || position > 2) throw new IllegalArgumentException("Invalid image position");
        resolver = context.getApplicationContext().getContentResolver();
        this.source = source;
        destination = file(context, draft, position);
    }

    @Override public String previewUri() { return Uri.fromFile(destination).toString(); }

    @Override public void discard() {
        IMPORTS.execute(() -> clearFolder(destination.getParentFile()));
    }

    @Override public int size() throws IOException {
        return (int) copyIfNeeded().length();
    }

    @Override public ChatImageUpload read() throws IOException {
        byte[] bytes = Files.readAllBytes(copyIfNeeded().toPath());
        if (bytes.length == 0 || bytes.length > StorageApi.CHAT_IMAGE_LIMIT) throw invalidImage();
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        String mime = supportedMime(bounds);
        // Picker URIs can be nameless. Declare a canonical extension without disclosing the source name.
        return new ChatImageUpload(bytes, mime, "." + mime.substring("image/".length()));
    }

    private File copyIfNeeded() throws IOException {
        return copyIfNeeded(1280, 80);
    }

    private File copyIfNeeded(int maxEdge, int jpegQuality) throws IOException {
        if (destination.isFile() && destination.length() > 0 &&
                destination.length() <= StorageApi.CHAT_IMAGE_LIMIT) {
            destination.getParentFile().setLastModified(System.currentTimeMillis());
            return destination;
        }
        if (source == null) throw invalidImage();
        File folder = destination.getParentFile();
        if (folder == null || (!folder.isDirectory() && !folder.mkdirs() && !folder.isDirectory())) {
            throw new IOException("Cannot create chat draft cache");
        }
        File temp = File.createTempFile("partial-", ".image", folder);
        try {
            try (InputStream input = resolver.openInputStream(source);
                 FileOutputStream output = new FileOutputStream(temp)) {
                if (input == null) throw invalidImage();
                byte[] buffer = new byte[8192];
                int total = 0, count;
                while ((count = input.read(buffer)) != -1) {
                    total += count;
                    if (total > 32 * 1024 * 1024) throw invalidImage();
                    output.write(buffer, 0, count);
                }
                if (total == 0) throw invalidImage();
            } catch (FileNotFoundException | SecurityException unavailable) {
                throw invalidImage();
            }
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(temp.getPath(), bounds);
            supportedMime(bounds);
            compress(temp, bounds, maxEdge, jpegQuality);
            Files.move(temp.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
            return destination;
        } finally {
            if (temp.exists()) temp.delete();
        }
    }

    private static void compress(File file, BitmapFactory.Options bounds, int maxEdge, int jpegQuality) throws IOException {
        int longest = Math.max(bounds.outWidth, bounds.outHeight);
        if (longest > 32768) throw invalidImage();
        Bitmap image;
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            image = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file), (decoder, info, src) -> {
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                int w = info.getSize().getWidth(), h = info.getSize().getHeight();
                float scale = Math.min(1f, (float) maxEdge / Math.max(w,h));
                decoder.setTargetSize(Math.max(1, Math.round(w*scale)), Math.max(1, Math.round(h*scale)));
            });
        } else {
            bounds.inJustDecodeBounds = false;
            bounds.inSampleSize = Math.max(1, Integer.highestOneBit(longest / maxEdge));
            image = BitmapFactory.decodeFile(file.getPath(), bounds);
            if (image == null) throw invalidImage();
            float scale = Math.min(1f, (float) maxEdge / Math.max(image.getWidth(), image.getHeight()));
            android.graphics.Matrix matrix = new android.graphics.Matrix();
            matrix.setScale(scale, scale);
            int orientation = new android.media.ExifInterface(file.getPath())
                    .getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1);
            if (orientation == 3) matrix.postRotate(180);
            if (orientation == 6) matrix.postRotate(90);
            if (orientation == 8) matrix.postRotate(270);
            image = Bitmap.createBitmap(image, 0, 0, image.getWidth(), image.getHeight(), matrix, true);
        }
        if (image.hasAlpha()) {
            Bitmap opaque = Bitmap.createBitmap(image.getWidth(), image.getHeight(), Bitmap.Config.ARGB_8888);
            android.graphics.Canvas canvas = new android.graphics.Canvas(opaque);
            canvas.drawColor(android.graphics.Color.WHITE);
            canvas.drawBitmap(image, 0, 0, null);
            image = opaque;
        }
        try (FileOutputStream out = new FileOutputStream(file)) {
            if (!image.compress(Bitmap.CompressFormat.JPEG, jpegQuality, out)) throw invalidImage();
        } finally { image.recycle(); }
    }

    private static String supportedMime(BitmapFactory.Options bounds) throws ApiFailure {
        String mime = bounds.outMimeType;
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0 ||
                !("image/jpeg".equals(mime) || "image/png".equals(mime) || "image/webp".equals(mime))) {
            throw invalidImage();
        }
        return mime;
    }

    static void discard(Context context, String draft) {
        if (draft != null) IMPORTS.execute(() -> clearFolder(folder(context, draft)));
    }

    static void keep(Context context, String draft) {
        File directory=folder(context,draft);
        if(directory.isDirectory())directory.setLastModified(System.currentTimeMillis());
    }

    static void prune(Context context, String activeDraft, String importing) {
        IMPORTS.execute(() -> pruneExpired(context, activeDraft, importing));
    }

    private static void pruneExpired(Context context, String activeDraft, String importing) {
        File[] folders = new File(context.getCacheDir(), CACHE_NAME).listFiles();
        if (folders == null) return;
        long cutoff = System.currentTimeMillis() - RETENTION;
        for (File dir : folders) {
            if (dir.isDirectory() && !dir.getName().equals(activeDraft)
                    && !dir.getName().equals(importing) && dir.lastModified() < cutoff) {
                clearFolder(dir);
            }
        }
    }

    private static File folder(Context context, String draft) {
        return new File(new File(context.getCacheDir(), CACHE_NAME), UUID.fromString(draft).toString());
    }

    private static File file(Context context, String draft, int position) {
        return new File(folder(context, draft), Integer.toString(position));
    }

    static Uri preview(Context context, String draft, int position) {
        return Uri.fromFile(file(context, draft, position));
    }

    static synchronized ArrayList<String> retainReadGrants(Context context, String draft, List<String> sources) {
        ContentResolver resolver = context.getContentResolver();
        ArrayList<String> owned = new ArrayList<>();
        for (String value : sources) {
            Set<String> drafts = READ_GRANTS.get(value);
            if(drafts!=null){
                drafts.add(draft);
                owned.add(value);
                continue;
            }
            Uri uri = Uri.parse(value);
            if (resolver.getPersistedUriPermissions().stream()
                    .anyMatch(permission -> permission.isReadPermission() && uri.equals(permission.getUri()))) {
                continue;
            }
            try {
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                READ_GRANTS.computeIfAbsent(value,key->new HashSet<>()).add(draft);
                owned.add(value);
            } catch (SecurityException ignored) {
                // The queued import can still copy a URI with a temporary read grant.
            }
        }
        return owned;
    }

    private static synchronized void restoreReadGrants(String draft,List<String> grants){
        for(String value:grants)READ_GRANTS.computeIfAbsent(value,key->new HashSet<>()).add(draft);
    }

    private static synchronized void releaseReadGrants(Context context,String draft,List<String> grants){
        for(String value:grants){
            Set<String> drafts=READ_GRANTS.get(value);
            if(drafts==null||!drafts.remove(draft)||!drafts.isEmpty())continue;
            READ_GRANTS.remove(value);
            try {
                context.getContentResolver().releasePersistableUriPermission(
                        Uri.parse(value), Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (SecurityException ignored) {
                // The provider or an earlier resumed import already released it.
            }
        }
    }

    interface ImportResult {
        void complete(boolean success);
    }

    static void prepare(Context context, String draft, List<String> sources, List<String> ownedGrants,
                        ImportResult completed) {
        restoreReadGrants(draft,ownedGrants);
        IMPORTS.execute(() -> {
            boolean success = false;
            try {
                for (int i = 0; i < sources.size(); i++) {
                    new BoxChatDraftImage(context, draft, i, Uri.parse(sources.get(i))).copyIfNeeded();
                }
                success = true;
            } catch (IOException | RuntimeException unavailable) {
                clearFolder(folder(context, draft));
            } finally {
                releaseReadGrants(context,draft,ownedGrants);
                boolean ready = success;
                ContextCompat.getMainExecutor(context).execute(() -> completed.complete(ready));
            }
        });
    }

    private static void clearFolder(File folder) {
        File[] files = folder.listFiles();
        if (files == null) return;
        for (File file : files) if (file.isFile()) file.delete();
        folder.delete();
    }

    private static ApiFailure invalidImage() {
        return new ApiFailure(400, "chat_invalid_image");
    }
}
