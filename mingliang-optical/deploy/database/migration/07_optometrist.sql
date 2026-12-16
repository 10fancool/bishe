-- =========================================================
-- 验光师档案补全：联系方式、执业资质、入职信息
-- =========================================================
USE ml_store;

ALTER TABLE optometrist
    ADD COLUMN phone     VARCHAR(32)  NULL COMMENT '手机号'      AFTER name,
    ADD COLUMN gender    VARCHAR(8)   DEFAULT '女' COMMENT '性别' AFTER phone,
    ADD COLUMN cert_no   VARCHAR(64)  NULL COMMENT '执业证书编号' AFTER title,
    ADD COLUMN intro     VARCHAR(500) NULL COMMENT '个人简介'     AFTER tags,
    ADD COLUMN hire_date DATE         NULL COMMENT '入职日期'     AFTER intro;

UPDATE optometrist SET
    phone = '13911110001', gender = '女', cert_no = 'YS-2014-110234',
    intro = '从业 12 年，专注青少年近视防控与渐进多焦点验配，累计验光 2 万余例。',
    hire_date = '2014-03-01'
WHERE id = 1;

UPDATE optometrist SET
    phone = '13911110002', gender = '男', cert_no = 'YS-2017-118765',
    intro = '擅长高度近视、屈光参差配镜方案设计，熟悉各类高折射率镜片特性。',
    hire_date = '2017-07-15'
WHERE id = 2;

UPDATE optometrist SET
    phone = '13911110003', gender = '女', cert_no = 'YS-2020-122341',
    intro = '专注儿童验光与视功能训练，擅长低龄儿童配合引导。',
    hire_date = '2020-09-01'
WHERE id = 3;

UPDATE optometrist SET
    phone = '13911110004', gender = '女', cert_no = 'YS-2015-113890',
    intro = '高级验光师，擅长渐进多焦点与干眼人群的配镜方案。',
    hire_date = '2015-05-20'
WHERE id = 4;
