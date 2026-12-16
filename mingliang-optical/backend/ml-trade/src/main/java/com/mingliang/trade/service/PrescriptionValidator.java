package com.mingliang.trade.service;

import static com.mingliang.common.security.RoleCode.*;

import com.mingliang.common.exception.BizException;
import com.mingliang.common.result.R;
import com.mingliang.trade.client.OptometryClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class PrescriptionValidator {
    private final OptometryClient optometryClient;

    public String validatePrescription(Long prescriptionId, Long memberId) {
        R<Map<String, Object>> result;
        try {
            result = optometryClient.detail(prescriptionId);
        } catch (Exception e) {
            log.error("调用门店服务校验处方失败 prescriptionId={}", prescriptionId, e);
            throw new BizException(503, "处方校验服务暂不可用，请稍后重试");
        }
        if (result == null || result.getCode() != 0 || result.getData() == null) {
            throw new BizException("处方不存在或已失效");
        }
        Map<String, Object> rx = result.getData();

        if (Boolean.TRUE.equals(rx.get("superseded"))) {
            throw new BizException(409, "处方已有更正版本，请选择最新处方");
        }
        Object rxMember = rx.get("memberId");
        if (rxMember == null || !String.valueOf(memberId).equals(String.valueOf(rxMember))) {
            throw new BizException(403, "该处方不属于当前会员");
        }
        if ("DRAFT".equals(rx.get("formStatus"))) {
            throw new BizException("未提交的验光草稿不能用于下单");
        }

        // 处方时效：超过失效日期必须重新验光，避免拿旧处方配镜
        Object validUntil = rx.get("validUntil");
        if (validUntil != null && !String.valueOf(validUntil).isBlank()) {
            try {
                LocalDate deadline = LocalDate
                        .parse(String.valueOf(validUntil).substring(0, 10));
                if (deadline.isBefore(LocalDate.now())) {
                    throw new BizException("处方已过期（有效期至 " + deadline + "），请重新验光后再下单");
                }
            } catch (BizException e) {
                throw e;
            } catch (Exception ignored) {
                throw new BizException(409, "处方有效期异常，请联系门店核对");
            }
        }

        if ("REJECTED".equals(rx.get("reviewStatus"))) {
            throw new BizException("该处方已被店长驳回，请重新验光后再下单");
        }
        if ("PENDING".equals(rx.get("reviewStatus"))) {
            throw new BizException("该处方仍在复核中，复核通过后才能下单");
        }
        Object reviewStatus = rx.get("reviewStatus");
        if (reviewStatus != null
                && !"APPROVED".equals(reviewStatus)
                && !"NOT_REQUIRED".equals(reviewStatus)) {
            throw new BizException("处方状态不允许下单");
        }
        return String.valueOf(rx.getOrDefault("recordNo", "#" + prescriptionId));
    }
}
