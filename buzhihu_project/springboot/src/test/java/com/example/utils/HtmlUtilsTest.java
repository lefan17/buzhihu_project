package com.example.utils;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HtmlUtils 单元测试（XSS 清洗）。
 * 验证点：script 标签及内容被清除、事件属性被移除、javascript:/vbscript: 外链被剥离、
 * 白名单标签/样式保留、null 原样返回。
 */
class HtmlUtilsTest {

    @Test
    @DisplayName("sanitize：script 标签及其内容被清除，普通段落保留")
    void removesScriptTagsAndContent() {
        String dirty = "<p>你好</p><script>alert('xss')</script>";
        String clean = HtmlUtils.sanitize(dirty);

        assertThat(clean).isEqualTo("<p>你好</p>");
        assertThat(clean).doesNotContain("script").doesNotContain("alert");
    }

    @Test
    @DisplayName("sanitize：img 的 onerror 事件属性被移除，合法 src 保留")
    void stripsEventHandlersOnImg() {
        String clean = HtmlUtils.sanitize("<img src=\"x.png\" onerror=\"alert(1)\">");

        assertThat(clean).doesNotContain("onerror").doesNotContain("alert");
        assertThat(clean).contains("<img").contains("src=\"x.png\"");
    }

    @Test
    @DisplayName("sanitize：a 标签的 javascript:/vbscript: 协议 href 被剥离，文本保留")
    void stripsDangerousHrefProtocols() {
        String clean = HtmlUtils.sanitize("<a href=\"javascript:alert(1)\">点我</a>");

        assertThat(clean).isEqualTo("<a>点我</a>");
        assertThat(clean).doesNotContain("javascript:").doesNotContain("alert");

        String vb = HtmlUtils.sanitize("<a href=\"vbscript:msgbox(1)\">x</a>");
        assertThat(vb).doesNotContain("vbscript:");
    }

    @Test
    @DisplayName("sanitize：onclick 等事件属性被移除，style/class 白名单属性保留")
    void stripsOnclickButKeepsStyleAndClass() {
        String clean = HtmlUtils.sanitize(
                "<div onclick=\"evil()\" style=\"color:red\" class=\"box\">文本</div>");

        assertThat(clean).doesNotContain("onclick").doesNotContain("evil()");
        assertThat(clean).contains("style=\"color:red\"").contains("class=\"box\"").contains("文本");
    }

    @Test
    @DisplayName("sanitize：iframe/svg 等非白名单标签被移除")
    void removesIframeAndSvg() {
        String clean = HtmlUtils.sanitize("<iframe src=\"https://evil.example\"></iframe><p>ok</p>");

        assertThat(clean).isEqualTo("<p>ok</p>");
        assertThat(clean).doesNotContain("iframe").doesNotContain("evil.example");

        assertThat(HtmlUtils.sanitize("<svg><script>alert(1)</script></svg>")).isEmpty();
    }

    @Test
    @DisplayName("sanitize：合法 https 外链保留，target 等非白名单属性被移除")
    void keepsHttpsLinkAndStripsTarget() {
        String clean = HtmlUtils.sanitize(
                "<a href=\"https://example.com/a?b=1\" target=\"_blank\" rel=\"opener\">链接</a>");

        assertThat(clean).contains("href=\"https://example.com/a?b=1\"").contains("链接");
        assertThat(clean).doesNotContain("target=").doesNotContain("rel=");
    }

    @Test
    @DisplayName("sanitize：img 允许 data:image 内联图与 https 外链")
    void keepsSafeImageSources() {
        String dataImg = HtmlUtils.sanitize("<img src=\"data:image/png;base64,iVBORw0KGgo=\" alt=\"a\">");
        assertThat(dataImg).contains("src=\"data:image/png;base64,iVBORw0KGgo=\"").contains("alt=\"a\"");

        String httpsImg = HtmlUtils.sanitize("<img src=\"https://cdn.example.com/p.png\">");
        assertThat(httpsImg).contains("src=\"https://cdn.example.com/p.png\"");
    }

    @Test
    @DisplayName("sanitize：null 返回 null，纯文本/转义实体原样保留")
    void handlesNullAndPlainText() {
        assertThat(HtmlUtils.sanitize(null)).isNull();
        assertThat(HtmlUtils.sanitize("纯文本内容")).isEqualTo("纯文本内容");
        assertThat(HtmlUtils.sanitize("<p>a &lt; b &amp;&amp; c</p>")).isEqualTo("<p>a &lt; b &amp;&amp; c</p>");
    }

    @Test
    @DisplayName("sanitize：富文本结构 <p>a<strong>b</strong></p> 保留 strong 标签与文本")
    void keepsStrongInsideParagraph() {
        assertThat(HtmlUtils.sanitize("<p>a<strong>b</strong></p>")).isEqualTo("<p>a<strong>b</strong></p>");
    }

    @Test
    @DisplayName("sanitize：wangEditor 上传的相对图片 <img src=\"/files/x.png\"> 清洗后 src 仍为 /files/x.png（不被清成空）")
    void keepsRelativeUploadedImageSrc() {
        String clean = HtmlUtils.sanitize("<p>图</p><img src=\"/files/x.png\" alt=\"x\">");

        assertThat(clean).contains("<img");
        assertThat(clean).contains("src=\"/files/x.png\"");
    }

    @Test
    @DisplayName("sanitize：img 的 javascript: 协议 src 被移除（连同 onerror 事件属性），不保留可执行脚本链接")
    void stripsJavascriptImageSrc() {
        String clean = HtmlUtils.sanitize("<img src=\"javascript:alert(1)\" onerror=\"alert(2)\">");

        assertThat(clean).doesNotContain("javascript:").doesNotContainIgnoringCase("onerror").doesNotContain("alert");
    }

    @Test
    @DisplayName("sanitize：script 标签与 onerror 事件属性同时出现时全部移除，正常文本与相对图片 src 保留")
    void stripsScriptAndEventHandlersTogether() {
        String clean = HtmlUtils.sanitize(
                "<p>安全文本</p><script>alert(1)</script><img src=\"/files/x.png\" onerror=\"alert(2)\">");

        assertThat(clean).contains("安全文本").contains("src=\"/files/x.png\"");
        assertThat(clean).doesNotContain("<script").doesNotContainIgnoringCase("onerror").doesNotContain("alert");
    }
}
