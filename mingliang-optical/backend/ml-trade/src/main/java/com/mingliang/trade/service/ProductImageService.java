package com.mingliang.trade.service;

import com.mingliang.common.exception.BizException;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
public class ProductImageService {

    private static final long MAX_SIZE = 5 * 1024 * 1024;
    private static final Set<String> EXTENSIONS = Set.of("jpg", "jpeg", "png", "webp", "gif");

    @Value("${ml.upload-dir:uploads}")
    private String uploadDir;

    private Path productDir;

    @PostConstruct
    public void init() throws IOException {
        productDir = Path.of(uploadDir, "products").toAbsolutePath().normalize();
        Files.createDirectories(productDir);
    }

    public String store(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BizException("请选择商品图片");
        }
        if (file.getSize() > MAX_SIZE) {
            throw new BizException("图片不能超过 5MB");
        }
        String contentType = file.getContentType();
        if (contentType == null || !contentType.toLowerCase(Locale.ROOT).startsWith("image/")) {
            throw new BizException("仅支持图片文件");
        }

        String extension = extension(file.getOriginalFilename());
        if (!EXTENSIONS.contains(extension)) {
            throw new BizException("仅支持 jpg、png、webp、gif 图片");
        }

        String fileName = UUID.randomUUID().toString().replace("-", "") + "." + extension;
        Path target = productDir.resolve(fileName).normalize();
        if (!target.startsWith(productDir)) {
            throw new BizException("非法文件路径");
        }
        try {
            Files.copy(file.getInputStream(), target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new BizException("图片保存失败，请稍后重试");
        }
        return "/api/trade/images/" + fileName;
    }

    private String extension(String originalName) {
        if (originalName == null || !originalName.contains(".")) {
            return "";
        }
        return originalName.substring(originalName.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    }
}
