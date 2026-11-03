package com.example.apk1handler.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 目标文件识别与改名的回归守卫：这几条判断决定了「去掉 .1 后缀」会不会截错名字、
 * 会不会把一个非 APK 的文件塞给系统安装器。
 */
public class FileUtilsTest {

    private static final String APK_MIME = FileUtils.APK_MIME_TYPE;

    @Test
    public void installerContractMimeTypeIsPackageArchive() {
        assertEquals("application/vnd.android.package-archive", APK_MIME);
    }

    @Test
    public void detectsWeChatRenamedApk() {
        assertTrue(FileUtils.isApkWithOneSuffix("downloads/wechat-release.apk.1", null));
        assertTrue(FileUtils.isApkWithOneSuffix("Tool.apk.1", "application/octet-stream"));
    }

    @Test
    public void rejectsNamesThatMerelyEndWithDotOne() {
        // 旧实现把任何 .1 结尾都当成目标，会把版本号尾巴削掉
        assertFalse(FileUtils.isApkWithOneSuffix("app-release-v1.2.1", null));
        assertFalse(FileUtils.isApkWithOneSuffix("photo.1", "image/jpeg"));
        assertFalse(FileUtils.isApkWithOneSuffix("notes.txt.1", "text/plain"));
        assertFalse(FileUtils.isApkWithOneSuffix("app.apk", null));
        assertFalse(FileUtils.isApkWithOneSuffix(null, null));
    }

    @Test
    public void acceptsDotOneWhenSenderAlreadyDeclaresApkMime() {
        assertTrue(FileUtils.isApkWithOneSuffix("mystery-download.1", APK_MIME));
    }

    @Test
    public void stripsSuffixAndAlwaysEndsWithApk() {
        assertEquals("wechat-release.apk", FileUtils.getRealApkName("wechat-release.apk.1"));
        assertEquals("Tool.apk", FileUtils.getRealApkName("Tool.apk.1"));
        assertEquals("mystery.apk", FileUtils.getRealApkName("mystery.1"));
        assertEquals("already.apk", FileUtils.getRealApkName("already.apk"));
        assertEquals("keep.name", FileUtils.getRealApkName("keep.name"));
        assertEquals("A.APK", FileUtils.getRealApkName("A.APK.1"));
    }

    @Test
    public void onlyApkCandidatesAreWorthCopying() {
        assertTrue(FileUtils.looksLikeApk("x.apk", null));
        assertTrue(FileUtils.looksLikeApk("x.apk.1", null));
        assertTrue(FileUtils.looksLikeApk("x.zip", APK_MIME));
        assertTrue(FileUtils.looksLikeApk(null, APK_MIME));
        assertFalse(FileUtils.looksLikeApk("x.txt", "text/plain"));
        assertFalse(FileUtils.looksLikeApk("x.1", "application/octet-stream"));
        assertFalse(FileUtils.looksLikeApk(null, null));
    }

    @Test
    public void contentCheckNeedsAnAndroidManifestEntry() throws IOException {
        File realApk = writeZip("AndroidManifest.xml", "classes.dex", "resources.arsc");
        assertTrue(FileUtils.isApkFile(realApk));

        File zipWithoutManifest = writeZip("readme.txt");
        assertFalse(FileUtils.isApkFile(zipWithoutManifest));
    }

    @Test
    public void junkEmptyAndMissingFilesAreNotApks() throws IOException {
        File junk = File.createTempFile("junk", ".bin");
        junk.deleteOnExit();
        try (FileOutputStream out = new FileOutputStream(junk)) {
            out.write("PK not really a zip payload".getBytes(StandardCharsets.UTF_8));
        }
        assertFalse(FileUtils.isApkFile(junk));

        File empty = File.createTempFile("empty", ".apk");
        empty.deleteOnExit();
        assertFalse(FileUtils.isApkFile(empty));

        assertFalse(FileUtils.isApkFile(new File("does-not-exist.apk")));
        assertFalse(FileUtils.isApkFile(Files.createTempDirectory("dir").toFile()));
    }

    private File writeZip(String... entryNames) throws IOException {
        File file = File.createTempFile("sample", ".apk");
        file.deleteOnExit();
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(file))) {
            for (String entryName : entryNames) {
                out.putNextEntry(new ZipEntry(entryName));
                out.write("stub-content".getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
        return file;
    }
}
