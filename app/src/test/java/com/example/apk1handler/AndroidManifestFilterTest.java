package com.example.apk1handler;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * intent-filter 匹配守卫。
 * <p>
 * 起因：微信「更多打开方式」里看不到本应用。AOSP 的 IntentFilter.matchData() 规定
 * 只声明 scheme 不声明 mimeType 的过滤器仅匹配 type==null 的 Intent（"if (type != null)
 * return NO_MATCH_TYPE"），只声明 mimeType 不声明 scheme 的过滤器匹配不到任何带 URI 的
 * Intent。所以 VIEW 过滤器里 scheme 与 mimeType 必须成对出现，否则入口直接失效。
 * 这类问题静态检查看不出来，只有真机的「打开方式」列表会暴露，因此锁成单元测试。
 */
public class AndroidManifestFilterTest {

    private static final String APK_MIME = "application/vnd.android.package-archive";
    private static final String OCTET_STREAM = "application/octet-stream";

    @Test
    public void everyTypedViewFilterAlsoDeclaresScheme() {
        for (Filter view : viewFilters()) {
            boolean typedButNoScheme = view.schemes.isEmpty() && !view.mimeTypes.isEmpty();
            assertFalse("VIEW 过滤器声明了 mimeType 却没有 scheme，带 URI 的 Intent 永远匹配不到："
                    + view.body, typedButNoScheme);
        }
    }

    @Test
    public void wildcardFilterExistsForUnknownSourceTypes() {
        boolean found = false;
        for (Filter view : viewFilters()) {
            if (view.mimeTypes.contains("*/*") && !view.schemes.isEmpty()) {
                found = true;
            }
        }
        assertTrue("必须有一个同时声明 scheme 与 */* 的 VIEW 过滤器，"
                + "否则来源给出别的类型（微信对 .1 后缀常回落成 octet-stream 或自定义类型）时本应用不会出现在列表里", found);
    }

    @Test
    public void apkAndOctetStreamFiltersAreSchemePaired() {
        assertSchemePairedWithType(APK_MIME);
        assertSchemePairedWithType(OCTET_STREAM);
    }

    private void assertSchemePairedWithType(String mime) {
        for (Filter view : viewFilters()) {
            if (view.mimeTypes.contains(mime) && !view.schemes.isEmpty()) {
                return;
            }
        }
        assertTrue("没有为 " + mime + " 准备「scheme + mimeType 成对」的 VIEW 过滤器", false);
    }

    /** 解析 AndroidManifest.xml 里所有含 ACTION_VIEW 的 intent-filter 块。 */
    private List<Filter> viewFilters() {
        String xml = readManifest();
        String noComments = stripXmlComments(xml);
        List<Filter> result = new ArrayList<>();
        int cursor = 0;
        while (true) {
            int start = noComments.indexOf("<intent-filter", cursor);
            if (start < 0) {
                break;
            }
            int end = noComments.indexOf("</intent-filter>", start);
            assertTrue("intent-filter 没有闭合", end > start);
            String body = noComments.substring(start, end);
            cursor = end + 1;
            if (body.contains("android.intent.action.VIEW")) {
                result.add(new Filter(body));
            }
        }
        assertFalse("manifest 里一个 VIEW intent-filter 都没有", result.isEmpty());
        return result;
    }

    private String readManifest() {
        List<String> candidates = new ArrayList<>();
        candidates.add("src/main/AndroidManifest.xml");
        candidates.add("app/src/main/AndroidManifest.xml");
        File base = new File(System.getProperty("basedir", "")).getAbsoluteFile();
        candidates.add(new File(base, "src/main/AndroidManifest.xml").getPath());
        candidates.add(new File(base, "../src/main/AndroidManifest.xml").getPath());
        for (String path : candidates) {
            File file = new File(path);
            if (file.isFile()) {
                try {
                    return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
                } catch (IOException e) {
                    throw new AssertionError("读不到 " + file.getAbsolutePath() + "：" + e);
                }
            }
        }
        throw new AssertionError("找不到 AndroidManifest.xml，试过：" + candidates
                + "（user.dir=" + System.getProperty("user.dir") + "）");
    }

    private static String stripXmlComments(String xml) {
        StringBuilder out = new StringBuilder(xml.length());
        int cursor = 0;
        while (true) {
            int start = xml.indexOf("<!--", cursor);
            if (start < 0) {
                out.append(xml, cursor, xml.length());
                break;
            }
            int end = xml.indexOf("-->", start);
            assertTrue("有未闭合的 XML 注释", end > start);
            out.append(xml, cursor, start);
            cursor = end + 3;
        }
        return out.toString();
    }

    private static final class Filter {
        final String body;
        final List<String> schemes = new ArrayList<>();
        final List<String> mimeTypes = new ArrayList<>();

        Filter(String body) {
            this.body = body.replaceAll("\\s+", " ").trim();
            collect(this.body, "android:scheme=\"", schemes);
            collect(this.body, "android:mimeType=\"", mimeTypes);
        }

        private static void collect(String text, String key, List<String> into) {
            int cursor = 0;
            while (true) {
                int at = text.indexOf(key, cursor);
                if (at < 0) {
                    return;
                }
                int valueStart = at + key.length();
                int valueEnd = text.indexOf('"', valueStart);
                assertNotNull("属性值没有结束引号：" + key, valueEnd > valueStart);
                into.add(text.substring(valueStart, valueEnd));
                cursor = valueEnd + 1;
            }
        }
    }
}
