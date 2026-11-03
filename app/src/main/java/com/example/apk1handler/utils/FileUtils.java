package com.example.apk1handler.utils;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.ZipFile;

public class FileUtils {

    public static final String APK_MIME_TYPE = "application/vnd.android.package-archive";

    private static final String APK_SUFFIX = ".apk";
    private static final String WECHAT_SUFFIX = ".1";

    /**
     * 从URI获取显示名。content:// 走 MediaStore 的 DISPLAY_NAME，拿不到时回落到路径末段；
     * 完全无法判断时返回 null（不再伪造一个 "unknown.apk"，否则会绕过 APK 判断）。
     */
    public static String getFileNameFromUri(Context context, Uri uri) {
        if (uri == null) {
            return null;
        }
        if ("content".equals(uri.getScheme())) {
            String displayName = queryDisplayName(context, uri);
            if (displayName != null && !displayName.isEmpty()) {
                return displayName;
            }
        }
        String path = uri.getPath() != null ? uri.getPath() : uri.toString();
        int cut = path.lastIndexOf('/');
        String tail = cut >= 0 ? path.substring(cut + 1) : path;
        return tail.isEmpty() ? null : tail;
    }

    private static String queryDisplayName(Context context, Uri uri) {
        Cursor cursor = null;
        try {
            cursor = context.getContentResolver().query(uri, null, null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                int nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (nameIndex >= 0) {
                    return cursor.getString(nameIndex);
                }
            }
        } catch (RuntimeException e) {
            // 个别 provider 不支持 query，交给调用方按路径末段回落
            return null;
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return null;
    }

    /**
     * 是否为微信加了 .1 后缀的APK。
     * 只认严格的 .apk.1；文件名以 .1 结尾但来源已声明MIME是APK 的情况也接受，
     * 这样 app-release-v1.2.1、photo.1 这类名字不会再被当成目标文件而截错名字。
     */
    public static boolean isApkWithOneSuffix(String fileName, String mimeType) {
        if (fileName == null) {
            return false;
        }
        String lower = fileName.toLowerCase();
        if (lower.endsWith(APK_SUFFIX + WECHAT_SUFFIX)) {
            return true;
        }
        return lower.endsWith(WECHAT_SUFFIX) && APK_MIME_TYPE.equalsIgnoreCase(mimeType);
    }

    /** 不看MIME、只认 .apk.1 的判定。 */
    public static boolean isApkWithOneSuffix(String fileName) {
        return isApkWithOneSuffix(fileName, null);
    }

    /**
     * 去掉微信加的 .1，并保证结果以 .apk 结尾。
     * 例：app-release.apk.1 → app-release.apk；somefile.1 → somefile.apk；x.apk → x.apk。
     */
    public static String getRealApkName(String fileName) {
        if (fileName == null || !fileName.toLowerCase().endsWith(WECHAT_SUFFIX)) {
            return fileName;
        }
        String base = fileName.substring(0, fileName.length() - WECHAT_SUFFIX.length());
        return base.toLowerCase().endsWith(APK_SUFFIX) ? base : base + APK_SUFFIX;
    }

    /** 文件名或MIME任一线索表明它是APK，才值得花时间整份复制。 */
    public static boolean looksLikeApk(String fileName, String mimeType) {
        if (APK_MIME_TYPE.equalsIgnoreCase(mimeType)) {
            return true;
        }
        if (fileName == null) {
            return false;
        }
        String lower = fileName.toLowerCase();
        return lower.endsWith(APK_SUFFIX) || lower.endsWith(APK_SUFFIX + WECHAT_SUFFIX);
    }

    /**
     * 把URI指向的内容复制到应用缓存目录下的 targetName。
     * 中途失败或内容为空时不会留下半截文件给安装器去解析。
     */
    public static File copyToCache(Context context, Uri uri, String targetName) throws IOException {
        File outputFile = new File(context.getCacheDir(), targetName);
        if (outputFile.exists() && !outputFile.delete()) {
            throw new IOException("缓存中的同名旧文件正被占用，请稍后重试");
        }

        long copied = 0;
        try (InputStream inputStream = openStream(context, uri);
             OutputStream outputStream = new FileOutputStream(outputFile)) {
            byte[] buffer = new byte[8192];
            int bytesRead;
            while ((bytesRead = inputStream.read(buffer)) != -1) {
                outputStream.write(buffer, 0, bytesRead);
                copied += bytesRead;
            }
            outputStream.flush();
        } catch (IOException | RuntimeException e) {
            deleteQuietly(outputFile);
            throw e;
        }

        if (copied <= 0) {
            deleteQuietly(outputFile);
            throw new IOException("源文件是空的");
        }
        return outputFile;
    }

    private static InputStream openStream(Context context, Uri uri) throws IOException {
        InputStream inputStream;
        try {
            inputStream = context.getContentResolver().openInputStream(uri);
        } catch (SecurityException e) {
            // 授权过期/被收回时系统抛的是 SecurityException，转成可读的失败原因而不是让它崩掉进程
            throw new IOException("文件读取授权已失效，请回到微信重新打开该文件", e);
        }
        if (inputStream == null) {
            throw new IOException("系统没有提供该文件的数据流");
        }
        return inputStream;
    }

    /**
     * 校验文件内容确实是APK：本身是个zip，且包含 AndroidManifest.xml 条目。
     * 只靠文件名判断挡不住改名文件或下载不完整的文件。
     */
    public static boolean isApkFile(File file) {
        if (file == null || !file.isFile() || file.length() == 0) {
            return false;
        }
        try (ZipFile zipFile = new ZipFile(file)) {
            return zipFile.getEntry("AndroidManifest.xml") != null;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /** 按文件名判断是否APK（不含内容校验）。 */
    public static boolean isApkFile(String fileName) {
        return fileName != null && fileName.toLowerCase().endsWith(APK_SUFFIX);
    }

    /** 只清理本应用自己刚写坏的缓存副本，不涉及用户文件。 */
    public static void deleteQuietly(File file) {
        if (file != null && file.exists()) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }
}
