package com.mingliang.common.security;

import com.mingliang.common.context.UserContext;
import com.mingliang.common.exception.BizException;

import java.util.List;
import java.util.Objects;

/**
 * 数据归属校验。
 *
 * 规则：
 * 1. 消费者（CONSUMER）只能访问自己的会员数据，memberId 必须与 token 里的一致；
 * 2. 门店角色（店长/店员/验光师/加工/质检）只能操作本店数据；
 * 3. 总部运营（HQ_OPS）与系统管理员（SYS_ADMIN）不受限制。
 *
 * 注意：这些校验放在 Service 层，Controller 只做参数接收，
 * 避免有人绕过某个入口直接调 Service 时丢掉校验。
 */
public final class CurrentUserGuard {

    private CurrentUserGuard() {
    }

    public static boolean isConsumer() {
        return UserContext.hasRole(RoleCode.CONSUMER);
    }

    public static boolean isPrivileged() {
        return UserContext.hasRole(RoleCode.HQ_OPS) || UserContext.hasRole(RoleCode.SYS_ADMIN);
    }

    public static boolean isInternal() {
        return UserContext.isInternal();
    }

    public static void requireInternal() {
        if (!isInternal()) {
            throw new BizException(403, "仅允许内部服务调用");
        }
    }

    /** 消费者：只能看自己的会员数据 */
    public static void checkMember(Long memberId) {
        if (memberId == null) {
            return;
        }
        if (isConsumer()) {
            Long mine = UserContext.memberId();
            if (mine == null || !mine.equals(memberId)) {
                throw new BizException(403, "无权访问他人数据");
            }
        }
    }

    /** 门店角色：只能操作本店数据 */
    public static void checkStore(Long storeId) {
        if (storeId == null) {
            return;
        }
        // 定时任务/内部补偿等没有自然人上下文的调用，不做门店归属判断。
        if (isSystemContext()) {
            return;
        }
        if (isPrivileged()) {
            return;
        }
        if (isConsumer()) {
            return;
        }
        List<String> roles = UserContext.roles();
        boolean scoped = roles.stream().anyMatch(RoleCode.STORE_SCOPED::contains);
        if (!scoped) {
            throw new BizException(403, "账号未分配有效门店岗位，请联系管理员");
        }
        Long mine = UserContext.storeId();
        if (mine == null || !mine.equals(storeId)) {
            throw new BizException(403, "无权操作其他门店的数据");
        }
    }

    /**
     * 员工代客写操作前校验会员归属门店。
     *
     * 会员 storeId 为空 = 线上自助注册还没开卡：任何门店都可以首次服务，
     * 不在这里自动改归属，避免“第一个接待的人把会员抢走”。
     * 会员已经归属其他门店时直接 403，防止员工知道会员 ID 就到本店开单。
     *
     * memberStoreId 由调用方从用户服务读取；读不到时调用方必须 fail-closed，
     * 不能把 null 当成“未绑定”放行。
     */
    public static void checkMemberStore(Long memberStoreId, Long actingStoreId) {
        if (memberStoreId == null) {
            return;
        }
        if (isConsumer() || isPrivileged() || isSystemContext()) {
            return;
        }
        Long store = actingStoreId != null ? actingStoreId : UserContext.storeId();
        if (store == null) {
            throw new BizException(403, "账号未分配有效门店，无法代客办理");
        }
        if (!memberStoreId.equals(store)) {
            throw new BizException(403, "该会员归属其他门店，无法在本店办理");
        }
    }

    /** 要求至少具备其中一个角色 */
    public static void requireAnyRole(String... roles) {
        List<String> mine = UserContext.roles();
        for (String role : roles) {
            if (mine.contains(role)) {
                return;
            }
        }
        throw new BizException(403, "无权限执行该操作");
    }

    /**
     * 单据级授权格式：permission|resourceType|resourceId|storeId。
     * 只对当前动作、资源类型、具体单据和门店同时匹配时生效。
     */
    public static boolean hasResourceGrant(String permission, String resourceType,
                                           Long resourceId, Long storeId) {
        if (permission == null || resourceType == null || resourceId == null) {
            return false;
        }
        String expected = permission + "|" + resourceType + "|" + resourceId
                + "|" + (storeId == null ? "" : storeId);
        return UserContext.resourceGrants().contains(expected);
    }

    /**
     * 解析查询用的门店范围：
     * - 消费者：保持原样（由会员归属校验兜底）
     * - 总部/管理员：用前端传的（可为空，表示全部）
     * - 门店角色：强制本店；显式传别家门店直接 403
     * - 门店角色缺少 storeId / 账号没有任何有效岗位：直接 403（fail-closed）
     * - 定时任务等真正的系统调用：保持原样
     */
    public static Long resolveStore(Long requested) {
        if (isConsumer()) {
            return requested;
        }
        if (isPrivileged()) {
            return requested;
        }
        if (isSystemContext()) {
            return requested;
        }
        Long mine = UserContext.storeId();
        if (mine == null) {
            throw new BizException(403, "账号未分配有效门店，请联系管理员");
        }
        if (requested != null && !mine.equals(requested)) {
            throw new BizException(403, "无权查看其他门店的数据");
        }
        return mine;
    }

    /**
     * 没有自然人登录上下文的系统调用：
     * - 定时任务/本地方法直接调用时 ThreadLocal 为空；
     * - 服务间内部调用只带内部令牌、不带任何角色时。
     * 这两类调用不参与门店归属判断；带用户上下文的内部调用仍按正常规则校验。
     */
    private static boolean isSystemContext() {
        return UserContext.get() == null
                || (UserContext.isInternal() && UserContext.roles().isEmpty());
    }

    /** 只允许带有真实调用人上下文的内部批量显示查询，数据范围仍由每个服务过滤。 */
    public static void checkDisplayBatch(List<Long> ids) {
        requireInternal();
        if (UserContext.userId() == null || UserContext.roles().isEmpty()) {
            throw new BizException(403, "缺少查询人身份");
        }
        if (ids == null || ids.isEmpty() || ids.size() > 200 || ids.stream().anyMatch(Objects::isNull)) {
            throw new BizException(400, "批量查询需要 1 到 200 个有效编号");
        }
        if (isConsumer() && UserContext.memberId() == null) throw new BizException(403, "账号未关联会员");
    }
}
