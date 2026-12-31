package com.example.utils;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.safety.Safelist;

/**
 * HTML 消毒工具：富文本入库前清洗，防止存储型 XSS
 */
public class HtmlUtils {

    /**
     * 仅用于 jsoup 解析相对地址的占位 baseUri：相对链接（如 /files/x.png）的协议校验需要一个可解析的基地址；
     * 配合 preserveRelativeLinks(true) 后输出仍保持原相对地址，不会被改写为绝对 URL。
     */
    private static final String PLACEHOLDER_BASE_URI = "http://placeholder.invalid/";

    /**
     * 允许的标签/属性（relaxed 白名单 + wangeditor 常用样式）
     */
    private static final Safelist SAFELIST = Safelist.relaxed()
            .addAttributes(":all", "style", "class")
            .addAttributes("img", "src", "alt", "title", "width", "height")
            .addProtocols("img", "src", "http", "https", "data")
            // 保留 /files/xxx.png 这类站内相对 src（默认会被解析为 ""），同时仍按协议白名单拦截 javascript: 等
            .preserveRelativeLinks(true);

    private static final Document.OutputSettings OUTPUT = new Document.OutputSettings().prettyPrint(false);

    private HtmlUtils() {
    }

    /**
     * 清洗富文本，返回安全的 HTML；null 原样返回
     */
    public static String sanitize(String html) {
        if (html == null) {
            return null;
        }
        return Jsoup.clean(html, PLACEHOLDER_BASE_URI, SAFELIST, OUTPUT);
    }
}
