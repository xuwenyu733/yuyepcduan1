-- 离职申请与转正申请建表脚本（对应 LeaveApplyService / TransferApplyService）
-- 可重复执行（CREATE TABLE IF NOT EXISTS）

CREATE TABLE IF NOT EXISTS `zk_leave_apply` (
  `id`                  bigint        NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `apply_no`            varchar(64)   NOT NULL COMMENT '申请编号（LZyyyyMMddxxxx）',
  `applicant_name`      varchar(64)   NOT NULL COMMENT '申请人姓名',
  `dept_name`           varchar(128)  NOT NULL DEFAULT '' COMMENT '所属部门',
  `post_name`           varchar(64)   NOT NULL DEFAULT '' COMMENT '岗位',
  `leave_type`          varchar(32)   NOT NULL COMMENT '离职类型',
  `entry_date`          date          DEFAULT NULL COMMENT '入职日期',
  `expected_leave_date` date          NOT NULL COMMENT '预计离职日期',
  `reason`              varchar(1000) NOT NULL COMMENT '离职原因',
  `handover_note`       varchar(1000) NOT NULL DEFAULT '' COMMENT '工作交接说明',
  `status`              tinyint       NOT NULL DEFAULT 0 COMMENT '审批状态：0待审批 1已通过 2已驳回',
  `approve_remark`      varchar(500)  NOT NULL DEFAULT '' COMMENT '审批备注',
  `user_id`             bigint        DEFAULT NULL COMMENT '提交人用户ID',
  `tenant_id`           bigint        NOT NULL DEFAULT 1 COMMENT '租户编号',
  `creator`             varchar(64)   NOT NULL DEFAULT '' COMMENT '创建者',
  `create_time`         datetime      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updater`             varchar(64)   NOT NULL DEFAULT '' COMMENT '更新者',
  `update_time`         datetime      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted`             bit(1)        NOT NULL DEFAULT b'0' COMMENT '是否删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_tenant_apply_no` (`tenant_id`, `apply_no`),
  KEY `idx_tenant_deleted_status` (`tenant_id`, `deleted`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='离职申请表';

CREATE TABLE IF NOT EXISTS `zk_transfer_apply` (
  `id`                    bigint        NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `apply_no`              varchar(64)   NOT NULL COMMENT '申请编号（ZZyyyyMMddxxxx）',
  `applicant_name`        varchar(64)   NOT NULL COMMENT '申请人姓名',
  `dept_name`             varchar(128)  NOT NULL DEFAULT '' COMMENT '所属部门',
  `post_name`             varchar(64)   NOT NULL DEFAULT '' COMMENT '岗位',
  `probation_months`      int           NOT NULL DEFAULT 3 COMMENT '试用期（月）',
  `entry_date`            date          DEFAULT NULL COMMENT '入职日期',
  `expected_regular_date` date          NOT NULL COMMENT '预计转正日期',
  `work_summary`          varchar(2000) NOT NULL COMMENT '试用期工作总结',
  `self_evaluation`       varchar(2000) NOT NULL DEFAULT '' COMMENT '自我评价',
  `status`                tinyint       NOT NULL DEFAULT 0 COMMENT '审批状态：0待审批 1已通过 2已驳回',
  `approve_remark`        varchar(500)  NOT NULL DEFAULT '' COMMENT '审批备注',
  `user_id`               bigint        DEFAULT NULL COMMENT '提交人用户ID',
  `tenant_id`             bigint        NOT NULL DEFAULT 1 COMMENT '租户编号',
  `creator`               varchar(64)   NOT NULL DEFAULT '' COMMENT '创建者',
  `create_time`           datetime      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updater`               varchar(64)   NOT NULL DEFAULT '' COMMENT '更新者',
  `update_time`           datetime      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted`               bit(1)        NOT NULL DEFAULT b'0' COMMENT '是否删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_tenant_apply_no` (`tenant_id`, `apply_no`),
  KEY `idx_tenant_deleted_status` (`tenant_id`, `deleted`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='转正申请表';
