package com.mingliang.common.security;

/**
 * 角色码唯一常量（与数据库 sys_role.code 一一对应）。
 *
 * 角色码此前以字符串字面量散落在各模块的注解、Service 与测试里，
 * 新增 ORDER_AUDIT 后开始漂移；统一收敛到本类，避免拼写与口径不一致。
 * 业务对象资源类型统一使用 {@link #RESOURCE_OPTOMETRY}（历史拼写 OPTIMETRY 已迁移）。
 */
public final class RoleCode {

    public static final String SYS_ADMIN = "SYS_ADMIN";
    public static final String HQ_OPS = "HQ_OPS";
    public static final String STORE_MGR = "STORE_MGR";
    public static final String ORDER_AUDIT = "ORDER_AUDIT";
    public static final String OPTOMETRY = "OPTOMETRY";
    public static final String LAB = "LAB";
    public static final String QC = "QC";
    public static final String SALES = "SALES";
    public static final String CONSUMER = "CONSUMER";

    /** 业务对象资源类型：验光单（历史拼写 OPTIMETRY 已在 38 号迁移中统一） */
    public static final String RESOURCE_OPTOMETRY = "OPTOMETRY";

    /** 门店范围岗位集合：这些岗位的任何账号都只能操作本门店数据 */
    public static final java.util.Set<String> STORE_SCOPED =
            java.util.Set.of(STORE_MGR, SALES, OPTOMETRY, LAB, QC, ORDER_AUDIT);

    /** 特权角色：总部运营 / 系统管理员，不受门店范围限制 */
    public static final java.util.Set<String> PRIVILEGED = java.util.Set.of(HQ_OPS, SYS_ADMIN);

    private RoleCode() {
    }
}
