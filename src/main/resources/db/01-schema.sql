-- 数字衣橱数据库初始化脚本（MySQL 8，可重复执行）
-- 字段与《概要设计规约》2.6.4 一致；表间关联为逻辑外键，由业务层校验归属。
SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS auth_provider (
    provider_id   INT          NOT NULL AUTO_INCREMENT COMMENT '来源主键',
    provider_name VARCHAR(32)  NOT NULL COMMENT '认证来源名称',
    enabled       TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '是否启用',
    capabilities  JSON         NOT NULL COMMENT '支持的认证能力，不含密钥',
    PRIMARY KEY (provider_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='认证来源';

CREATE TABLE IF NOT EXISTS `user` (
    user_id         INT          NOT NULL AUTO_INCREMENT COMMENT '用户主键',
    provider_id     INT          NOT NULL DEFAULT 1 COMMENT '认证来源',
    platform_id     VARCHAR(128) NOT NULL COMMENT '平台标识，与来源联合唯一',
    nickname        VARCHAR(32)  NOT NULL COMMENT '显示昵称',
    avatar_photo_id INT          NULL COMMENT '当前头像编号，唯一',
    status          TINYINT      NOT NULL DEFAULT 1 COMMENT '1正常 2停用 3待注销',
    created_at      DATETIME     NOT NULL COMMENT '注册时间',
    updated_at      DATETIME     NOT NULL COMMENT '资料更新时间',
    PRIMARY KEY (user_id),
    UNIQUE KEY uk_user_provider_platform (provider_id, platform_id),
    UNIQUE KEY uk_user_avatar (avatar_photo_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户';

CREATE TABLE IF NOT EXISTS session (
    session_id     BIGINT   NOT NULL AUTO_INCREMENT COMMENT '会话主键',
    user_id        INT      NOT NULL COMMENT '所属账号',
    provider_id    INT      NOT NULL DEFAULT 1 COMMENT '认证来源',
    token_hash     CHAR(64) NOT NULL COMMENT '凭据摘要，唯一',
    status         TINYINT  NOT NULL DEFAULT 1 COMMENT '1有效 2过期 3撤销',
    created_at     DATETIME NOT NULL COMMENT '建立时间',
    last_active_at DATETIME NOT NULL COMMENT '最近校验时间',
    expire_at      DATETIME NOT NULL COMMENT '到期时间',
    PRIMARY KEY (session_id),
    UNIQUE KEY uk_session_token_hash (token_hash),
    KEY idx_session_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='会话';

CREATE TABLE IF NOT EXISTS city (
    city_id    VARCHAR(32) NOT NULL COMMENT '天气服务城市标识，主键',
    name       VARCHAR(64) NOT NULL COMMENT '城市名称',
    adm1       VARCHAR(64) NOT NULL COMMENT '省级行政区',
    country    VARCHAR(64) NOT NULL COMMENT '国家或地区',
    updated_at DATETIME    NOT NULL COMMENT '字典刷新时间',
    PRIMARY KEY (city_id),
    KEY idx_city_name (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='城市字典';

CREATE TABLE IF NOT EXISTS user_preference (
    preference_id     INT         NOT NULL AUTO_INCREMENT COMMENT '偏好主键',
    user_id           INT         NOT NULL COMMENT '所属账号，唯一',
    default_city_id   VARCHAR(32) NULL COMMENT '默认城市编号',
    default_occasion  VARCHAR(32) NULL COMMENT '常用场合，初始为日常',
    temperature_unit  CHAR(1)     NOT NULL DEFAULT 'C' COMMENT 'C摄氏度 F华氏度',
    source            VARCHAR(12) NOT NULL DEFAULT 'default' COMMENT 'default默认 user自设',
    updated_at        DATETIME    NOT NULL COMMENT '最近保存时间',
    PRIMARY KEY (preference_id),
    UNIQUE KEY uk_preference_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户偏好';

CREATE TABLE IF NOT EXISTS wardrobe (
    owner_id         INT     NOT NULL COMMENT '主键，与用户编号同值',
    initialized      TINYINT NOT NULL DEFAULT 0 COMMENT '是否完成首次建库',
    guide_dismissed  TINYINT NOT NULL DEFAULT 0 COMMENT '本次建库是否已跳过引导',
    last_entry_count INT     NOT NULL DEFAULT 0 COMMENT '最近一次录入会话的已入库件数',
    PRIMARY KEY (owner_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='衣橱';

CREATE TABLE IF NOT EXISTS tag_option (
    tag_id    INT         NOT NULL AUTO_INCREMENT COMMENT '标签编号',
    dimension TINYINT     NOT NULL COMMENT '1品类 2子类 3颜色 4季节',
    parent_id INT         NULL COMMENT '上级标签，子类指向品类',
    value     VARCHAR(64) NOT NULL COMMENT '标签显示值',
    PRIMARY KEY (tag_id),
    KEY idx_tag_dimension (dimension),
    KEY idx_tag_parent (parent_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='标签字典';

CREATE TABLE IF NOT EXISTS photo (
    photo_id      INT          NOT NULL AUTO_INCREMENT COMMENT '照片编号',
    owner_id      INT          NOT NULL COMMENT '关联的用户 ID',
    purpose       TINYINT      NOT NULL COMMENT '1衣物照片 2人体照片 3试穿结果',
    item_id       INT          NULL COMMENT '所属衣物，非衣物照片为空',
    original_key  VARCHAR(255) NOT NULL COMMENT '原图的对象存储 key',
    thumbnail_key VARCHAR(255) NOT NULL COMMENT '缩略图的对象存储 key',
    status        TINYINT      NOT NULL DEFAULT 1 COMMENT '1临时 2已保存 3待清理',
    created_at    DATETIME     NOT NULL COMMENT '上传时间',
    PRIMARY KEY (photo_id),
    KEY idx_photo_owner_status (owner_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='照片';

CREATE TABLE IF NOT EXISTS clothing_item (
    item_id       INT      NOT NULL AUTO_INCREMENT COMMENT '衣物编号',
    owner_id      INT      NOT NULL COMMENT '所属衣橱，与 wardrobe 主键同值',
    photo_id      INT      NULL COMMENT '当前照片',
    category      INT      NOT NULL COMMENT '品类标签',
    subcategory   INT      NOT NULL COMMENT '子类标签',
    primary_color INT      NOT NULL COMMENT '主色标签',
    season_mask   TINYINT  NOT NULL COMMENT '适用季节位掩码：春1 夏2 秋4 冬8',
    status        TINYINT  NOT NULL DEFAULT 1 COMMENT '1正常 2待删除 3已删除',
    updated_at    DATETIME NOT NULL COMMENT '最后保存时间',
    deleted_at    DATETIME NULL COMMENT '进入待删除的时间',
    PRIMARY KEY (item_id),
    KEY idx_item_owner_status (owner_id, status),
    KEY idx_item_photo (photo_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='衣物';

CREATE TABLE IF NOT EXISTS recognition_suggestion (
    suggestion_id   INT          NOT NULL AUTO_INCREMENT COMMENT '建议编号',
    request_id      VARCHAR(64)  NOT NULL COMMENT '所属识别请求',
    photo_id        INT          NOT NULL COMMENT '对应照片',
    item_id         INT          NULL COMMENT '提交后对应的衣物',
    field_name      TINYINT      NOT NULL COMMENT '1品类 2子类 3颜色 4季节',
    suggested_value VARCHAR(64)  NOT NULL COMMENT '识别返回值',
    confidence      FLOAT        NOT NULL COMMENT '置信度',
    recognized      TINYINT      NOT NULL DEFAULT 1 COMMENT '是否识别成功',
    status          TINYINT      NOT NULL DEFAULT 1 COMMENT '1待确认 2已采纳 3已修改 4未采纳',
    PRIMARY KEY (suggestion_id),
    KEY idx_suggestion_request (request_id),
    KEY idx_suggestion_photo (photo_id),
    KEY idx_suggestion_item (item_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='识别建议';

CREATE TABLE IF NOT EXISTS weather_snapshot (
    snapshot_id  BIGINT        NOT NULL AUTO_INCREMENT COMMENT '快照标识',
    city_id      VARCHAR(32)   NOT NULL COMMENT '目标城市标识',
    weather_date DATE          NOT NULL COMMENT '目标城市的当地日期',
    min_temp_c   DECIMAL(7,4)  NOT NULL COMMENT '当日最低气温，单位℃',
    phenomenon   VARCHAR(32)   NOT NULL COMMENT '统一的天气现象名称',
    source       VARCHAR(16)   NOT NULL COMMENT 'SERVICE 或 MANUAL',
    data_at      DATETIME      NOT NULL COMMENT '服务实况时间或手动确认时间',
    attributions TEXT          NULL COMMENT '服务返回的归因信息，JSON 数组',
    PRIMARY KEY (snapshot_id),
    KEY idx_weather_city_date (city_id, weather_date, source)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='天气快照';

CREATE TABLE IF NOT EXISTS recommendation (
    recommendation_id INT          NOT NULL AUTO_INCREMENT COMMENT '推荐标识',
    owner_id          INT          NOT NULL COMMENT '所属用户',
    request_id        VARCHAR(64)  NOT NULL COMMENT '生成请求标识',
    snapshot_id       BIGINT       NOT NULL COMMENT '天气快照标识',
    occasion          VARCHAR(16)  NOT NULL DEFAULT '日常' COMMENT '场合',
    reason            TEXT         NOT NULL COMMENT '搭配理由',
    generated_at      DATETIME     NOT NULL COMMENT '首次生成时间',
    displayed_at      DATETIME     NULL COMMENT '首次完整展示确认时间',
    status            VARCHAR(16)  NULL COMMENT '已展示/已采用/已失效，展示前为空',
    adopted_at        DATETIME     NULL COMMENT '首次采用时间',
    PRIMARY KEY (recommendation_id),
    UNIQUE KEY uk_recommendation_request (owner_id, request_id),
    KEY idx_recommendation_owner (owner_id, status, generated_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='推荐';

CREATE TABLE IF NOT EXISTS recommendation_item (
    recommendation_id INT          NOT NULL COMMENT '所属推荐',
    set_role          VARCHAR(12)  NOT NULL COMMENT 'ORIGINAL/CURRENT/ADOPTED',
    item_id           INT          NOT NULL COMMENT '衣物标识',
    position_no       SMALLINT     NOT NULL COMMENT '显示顺序，从 1 开始',
    item_label        VARCHAR(128) NOT NULL COMMENT '写入时的衣物名称或品类描述',
    PRIMARY KEY (recommendation_id, set_role, item_id),
    UNIQUE KEY uk_rec_item_position (recommendation_id, set_role, position_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='推荐组合明细';

CREATE TABLE IF NOT EXISTS feedback_rule (
    rule_id           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '反馈记录标识',
    owner_id          INT          NOT NULL COMMENT '提交反馈的用户',
    recommendation_id INT          NOT NULL COMMENT '来源推荐标识',
    type              VARCHAR(16)  NOT NULL COMMENT '整套拒绝 或 单件排除',
    item_id           INT          NULL COMMENT '单件排除时填写',
    combination_key   VARCHAR(512) NULL COMMENT '整套拒绝时填写，去重升序逗号分隔',
    created_at        DATETIME     NOT NULL COMMENT '反馈生效时间',
    revoked_at        DATETIME     NULL COMMENT '首次撤销时间',
    PRIMARY KEY (rule_id),
    KEY idx_rule_owner_type (owner_id, type, revoked_at),
    KEY idx_rule_recommendation (recommendation_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='反馈规则';

CREATE TABLE IF NOT EXISTS body_profile (
    profile_id INT      NOT NULL AUTO_INCREMENT COMMENT '档案编号',
    user_id    INT      NOT NULL COMMENT '所属用户，唯一',
    photo_id   INT      NOT NULL COMMENT '当前人体照，引用 photo',
    version    INT      NOT NULL DEFAULT 1 COMMENT '并发校验版本，从 1 递增',
    updated_at DATETIME NOT NULL COMMENT '最近换图或建档时间',
    PRIMARY KEY (profile_id),
    UNIQUE KEY uk_profile_user (user_id),
    UNIQUE KEY uk_profile_photo (photo_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='人体档案';

CREATE TABLE IF NOT EXISTS outfit (
    outfit_id         INT         NOT NULL AUTO_INCREMENT COMMENT '搭配编号',
    user_id           INT         NOT NULL COMMENT '所属用户',
    name              VARCHAR(20) NOT NULL COMMENT '用户内唯一的搭配名称',
    recommendation_id INT         NULL COMMENT '来源推荐，手动创建时为空',
    created_at        DATETIME    NOT NULL COMMENT '创建时间',
    updated_at        DATETIME    NOT NULL COMMENT '最近修改时间',
    PRIMARY KEY (outfit_id),
    UNIQUE KEY uk_outfit_user_name (user_id, name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='搭配';

CREATE TABLE IF NOT EXISTS outfit_item (
    outfit_id INT         NOT NULL COMMENT '所属搭配',
    item_id   INT         NOT NULL COMMENT '关联衣物',
    slot      VARCHAR(16) NOT NULL COMMENT '部位：外套/上装/裤装/裙装/连体装/套装与专用服装/家居服/鞋履/配饰',
    PRIMARY KEY (outfit_id, item_id),
    UNIQUE KEY uk_outfit_slot (outfit_id, slot)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='搭配成员';

CREATE TABLE IF NOT EXISTS try_on_record (
    record_id        INT          NOT NULL AUTO_INCREMENT COMMENT '本地任务编号',
    user_id          INT          NOT NULL COMMENT '所属用户',
    profile_id       INT          NULL COMMENT '来源档案，删除后置空',
    profile_version  INT          NOT NULL COMMENT '提交时档案版本',
    outfit_id        INT          NULL COMMENT '来源搭配，自选或已删时为空',
    request_id       VARCHAR(64)  NOT NULL COMMENT '幂等请求号，全局唯一',
    external_task_id VARCHAR(96)  NULL COMMENT '外部任务号，未受理时为空',
    status           VARCHAR(16)  NOT NULL COMMENT '任务状态',
    consented_at     DATETIME     NOT NULL COMMENT '本次授权确认时间',
    snapshot         JSON         NOT NULL COMMENT '名称、衣物编号和名称快照',
    temp_key         VARCHAR(160) NULL COMMENT '合格结果待保存时的临时键',
    result_photo_id  INT          NULL COMMENT '成功后引用共享结果图',
    error_code       VARCHAR(48)  NULL COMMENT '异常原因码，正常时为空',
    created_at       DATETIME     NOT NULL COMMENT '创建时间',
    completed_at     DATETIME     NULL COMMENT '进入终态的时间',
    PRIMARY KEY (record_id),
    UNIQUE KEY uk_tryon_request (request_id),
    UNIQUE KEY uk_tryon_external (external_task_id),
    UNIQUE KEY uk_tryon_result_photo (result_photo_id),
    KEY idx_tryon_history (user_id, status, completed_at, record_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='试穿记录';
