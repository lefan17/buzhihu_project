package com.example.controller;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.lang.Dict;
import cn.hutool.core.thread.ThreadUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import com.example.common.Result;
import com.example.common.enums.ResultCodeEnum;
import com.example.common.enums.RoleEnum;
import com.example.entity.Account;
import com.example.exception.CustomException;
import com.example.utils.AuthUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletResponse;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URLEncoder;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * 文件接口
 */
@RestController
@RequestMapping("/files")
public class FileController {

    // 文件上传存储路径（由 application.yml 的 app.upload-dir / 环境变量 UPLOAD_DIR 配置；
    // 未配置时回退为后端工作目录下的 files/）
    @Value("${app.upload-dir:}")
    private String uploadDirConfig;

    // 仅允许图片，扩展名与魔数必须同时匹配。
    private static final List<String> ALLOWED_EXT = Arrays.asList(
            "jpg", "jpeg", "png", "gif", "webp", "bmp");

    // 单文件上限 20MB
    private static final long MAX_FILE_SIZE = 20L * 1024 * 1024;

    @Resource
    private AuthUtils authUtils;

    @Value("${public-base-url:}")
    private String publicBaseUrl;

    /**
     * 解析上传/读取目录：优先 app.upload-dir（UPLOAD_DIR），未配置时回退为工作目录下的 files/。
     * 以「/」结尾，便于后续与文件名直接拼接。
     */
    private String uploadDir() {
        String dir = (uploadDirConfig == null || uploadDirConfig.trim().isEmpty())
                ? System.getProperty("user.dir") + "/files/"
                : uploadDirConfig.trim();
        return (dir.endsWith("/") || dir.endsWith("\\")) ? dir : dir + "/";
    }

    /**
     * 生成文件访问地址：配置了 public-base-url 用它做前缀，否则返回相对路径 /files/xxx（前端按当前域名解析）。
     * 不再硬编码 http://ip:port，避免生产环境把 localhost 外链带到产物里。
     */
    private String fileUrl(String fileName) {
        String base = publicBaseUrl == null ? "" : publicBaseUrl.trim();
        if (base.isEmpty()) {
            return "/files/" + fileName;
        }
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + "/files/" + fileName;
    }

    /**
     * 校验文件扩展名、大小与文件头魔数。
     */
    private String checkFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            return "文件不能为空";
        }
        if (file.getSize() > MAX_FILE_SIZE) {
            return "文件大小不能超过 20MB";
        }
        String fileName = file.getOriginalFilename();
        String ext = fileName == null ? "" : fileName.substring(fileName.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        if (!ALLOWED_EXT.contains(ext)) {
            return "不支持的文件类型：" + ext;
        }
        try {
            byte[] header = file.getInputStream().readNBytes(12);
            if (!matchesMagic(ext, header)) {
                return "文件内容与图片扩展名不匹配";
            }
        } catch (IOException e) {
            return "无法读取上传文件";
        }
        return null;
    }

    private boolean matchesMagic(String ext, byte[] h) {
        if (h.length < 3) {
            return false;
        }
        return switch (ext) {
            case "jpg", "jpeg" -> (h[0] & 0xFF) == 0xFF && (h[1] & 0xFF) == 0xD8 && (h[2] & 0xFF) == 0xFF;
            case "png" -> h.length >= 4 && (h[0] & 0xFF) == 0x89 && h[1] == 'P' && h[2] == 'N' && h[3] == 'G';
            case "gif" -> h[0] == 'G' && h[1] == 'I' && h[2] == 'F';
            case "bmp" -> h[0] == 'B' && h[1] == 'M';
            case "webp" -> h.length >= 12 && h[0] == 'R' && h[1] == 'I' && h[2] == 'F' && h[3] == 'F'
                    && h[8] == 'W' && h[9] == 'E' && h[10] == 'B' && h[11] == 'P';
            default -> false;
        };
    }

    private String extOf(MultipartFile file) {
        String fileName = file.getOriginalFilename();
        return fileName == null ? "" : fileName.substring(fileName.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    }

    /**
     * 上传文件必须登录（/files/** 不走全局拦截器，这里显式验签鉴权）
     */
    private Account requireLogin() {
        Account account = authUtils.current();
        if (account.getId() == null) {
            throw new CustomException(ResultCodeEnum.TOKEN_INVALID_ERROR);
        }
        return account;
    }

    private void requireAdmin() {
        Account account = authUtils.current();
        if (!RoleEnum.ADMIN.name().equals(account.getRole())) {
            throw new CustomException(ResultCodeEnum.NO_AUTH);
        }
    }

    /**
     * 把 flag 解析为受控目录下的真实路径，阻断 ../ 路径穿越。
     */
    private File safeFile(String flag) {
        // 合法文件名只可能是随机 hex + 扩展名（单段），任何路径分隔符、..、绝对路径一律拒绝；
        // 不依赖各操作系统对「绝对路径子节点」的不同处理，保证 Linux/Windows 行为一致。
        if (StrUtil.isEmpty(flag) || flag.contains("/") || flag.contains("\\") || flag.contains("..")) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR);
        }
        File base = new File(uploadDir());
        File target = new File(base, flag);
        try {
            if (!target.getCanonicalPath().startsWith(base.getCanonicalPath() + File.separator)) {
                throw new CustomException(ResultCodeEnum.PARAM_ERROR);
            }
        } catch (IOException e) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR);
        }
        return target;
    }

    private String contentTypeOf(String name) {
        String ext = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        switch (ext) {
            case "jpg":
            case "jpeg":
                return "image/jpeg";
            case "png":
                return "image/png";
            case "gif":
                return "image/gif";
            case "webp":
                return "image/webp";
            case "bmp":
                return "image/bmp";
            default:
                return "application/octet-stream";
        }
    }

    /**
     * 文件上传
     */
    @PostMapping("/upload")
    public Result upload(MultipartFile file) {
        requireLogin();
        String error = checkFile(file);
        if (error != null) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, error);
        }
        String fileName;
        synchronized (FileController.class) {
            fileName = UUID.randomUUID().toString().replace("-", "") + "." + extOf(file);
            ThreadUtil.sleep(1L);
        }
        try {
            String dir = uploadDir();
            if (!FileUtil.isDirectory(dir)) {
                FileUtil.mkdir(dir);
            }
            // 存储形式：随机 UUID + 扩展名，不使用原始文件名
            FileUtil.writeBytes(file.getBytes(), dir + fileName);
        } catch (Exception e) {
            throw new CustomException(ResultCodeEnum.FILE_UPLOAD_ERROR);
        }
        return Result.success(fileUrl(fileName));
    }

    /**
     * 富文本文件上传
     */
    @PostMapping("/editor/upload")
    public Dict editorUpload(MultipartFile file) {
        requireLogin();
        String error = checkFile(file);
        if (error != null) {
            return Dict.create().set("errno", 1).set("message", error);
        }
        String fileName;
        synchronized (FileController.class) {
            fileName = UUID.randomUUID().toString().replace("-", "") + "." + extOf(file);
            ThreadUtil.sleep(1L);
        }
        try {
            String dir = uploadDir();
            if (!FileUtil.isDirectory(dir)) {
                FileUtil.mkdir(dir);
            }
            FileUtil.writeBytes(file.getBytes(), dir + fileName);
        } catch (Exception e) {
            return Dict.create().set("errno", 1).set("message", "文件上传失败");
        }
        return Dict.create().set("errno", 0).set("data", CollUtil.newArrayList(Dict.create().set("url", fileUrl(fileName))));
    }

    /**
     * 获取文件（公开读取，做路径穿越校验）
     */
    @GetMapping("/{flag}")
    public void avatarPath(@PathVariable String flag, HttpServletResponse response) {
        try {
            File target = safeFile(flag);
            if (!target.isFile()) {
                response.setStatus(404);
                return;
            }
            response.addHeader("Content-Disposition", "inline;filename=" + URLEncoder.encode(flag, "UTF-8"));
            response.setContentType(contentTypeOf(flag));
            byte[] bytes = FileUtil.readBytes(target);
            OutputStream os = response.getOutputStream();
            os.write(bytes);
            os.flush();
            os.close();
        } catch (CustomException e) {
            response.setStatus(400);
        } catch (Exception e) {
            response.setStatus(500);
        }
    }

    /**
     * 删除文件（仅管理员）
     */
    @DeleteMapping("/{flag}")
    public Result delFile(@PathVariable String flag) {
        requireAdmin();
        File target = safeFile(flag);
        FileUtil.del(target);
        return Result.success();
    }
}
