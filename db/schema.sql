-- 微信支付 V3 协议仿真网关 SQLite 表结构（仅用于本地与内网仿真，禁止用于生产）

-- 项目（租户边界）
CREATE TABLE IF NOT EXISTS project (
    id TEXT PRIMARY KEY,                        -- 项目主键
    project_key TEXT NOT NULL UNIQUE,           -- 项目标识，全局唯一
    project_token_hash TEXT NOT NULL UNIQUE,    -- 项目令牌 SHA-256 哈希
    create_time INTEGER NOT NULL,               -- 创建时间（UTC 毫秒）
    update_time INTEGER NOT NULL                -- 更新时间（UTC 毫秒）
);

-- 商户（一个项目可绑定多个商户，mch_id 全局唯一）
CREATE TABLE IF NOT EXISTS merchant (
    id TEXT PRIMARY KEY,                        -- 商户主键
    project_id TEXT NOT NULL,                   -- 所属项目
    app_id TEXT NOT NULL,                       -- 公众号/小程序/APP 的 appid
    mch_id TEXT NOT NULL UNIQUE,                -- 微信支付商户号，全局唯一
    merchant_serial_no TEXT NOT NULL,           -- 商户证书序列号（40 位十六进制）
    merchant_private_key TEXT NOT NULL,         -- 商户私钥 PEM（交接入方签请求）
    merchant_public_key TEXT NOT NULL,          -- 商户公钥 PEM（仿真侧验签）
    api_v3_key TEXT NOT NULL,                   -- APIv3 密钥（32 字节）
    platform_public_key_id TEXT NOT NULL UNIQUE,-- 平台公钥 ID（PUB_KEY_ID_ + 32 位数字）
    platform_private_key TEXT NOT NULL,         -- 平台私钥 PEM（仿真侧签应答与回调）
    platform_public_key TEXT NOT NULL,          -- 平台公钥 PEM（交接入方验签）
    create_time INTEGER NOT NULL,               -- 创建时间（UTC 毫秒）
    update_time INTEGER NOT NULL,               -- 更新时间（UTC 毫秒）
    FOREIGN KEY (project_id) REFERENCES project (id)
);

-- 支付交易
CREATE TABLE IF NOT EXISTS pay_transaction (
    id TEXT PRIMARY KEY,                        -- 交易主键
    project_id TEXT NOT NULL,                   -- 所属项目
    mch_id TEXT NOT NULL,                       -- 商户号
    app_id TEXT NOT NULL,                       -- appid
    out_trade_no TEXT NOT NULL,                 -- 商户订单号
    transaction_id TEXT UNIQUE,                 -- 微信支付订单号（支付成功后生成）
    trade_type TEXT NOT NULL,                   -- 交易方式：JSAPI / APP
    description TEXT NOT NULL,                  -- 商品描述
    attach TEXT,                                -- 附加数据
    notify_url TEXT NOT NULL,                   -- 支付结果通知地址
    amount_total INTEGER NOT NULL,              -- 订单总金额（分）
    payer_total INTEGER,                        -- 用户实付金额（分）
    currency TEXT NOT NULL,                     -- 币种，CNY
    payer_openid TEXT,                          -- 付款用户 openid（JSAPI）
    trade_state TEXT NOT NULL,                  -- 交易状态：NOTPAY / SUCCESS / CLOSED
    prepay_id TEXT NOT NULL,                    -- 预支付交易会话标识
    success_time TEXT,                          -- 支付成功时间（ISO-8601 东八区）
    rule_snapshot TEXT NOT NULL,                -- 下单时规则快照 JSON
    auto_pay_due_at INTEGER,                    -- 自动支付执行时间（UTC 毫秒）
    close_due_at INTEGER,                       -- 定时关单执行时间（UTC 毫秒）
    create_time INTEGER NOT NULL,               -- 创建时间（UTC 毫秒）
    update_time INTEGER NOT NULL,               -- 更新时间（UTC 毫秒）
    UNIQUE (mch_id, out_trade_no)
);

CREATE INDEX IF NOT EXISTS idx_pay_transaction_project ON pay_transaction (project_id);
CREATE INDEX IF NOT EXISTS idx_pay_transaction_due ON pay_transaction (trade_state, auto_pay_due_at, close_due_at);

-- 退款单
CREATE TABLE IF NOT EXISTS refund (
    id TEXT PRIMARY KEY,                        -- 退款主键
    project_id TEXT NOT NULL,                   -- 所属项目
    mch_id TEXT NOT NULL,                       -- 商户号
    out_trade_no TEXT NOT NULL,                 -- 原商户订单号
    transaction_id TEXT NOT NULL,               -- 原微信支付订单号
    out_refund_no TEXT NOT NULL,                -- 商户退款单号
    refund_id TEXT NOT NULL UNIQUE,             -- 微信支付退款单号
    reason TEXT,                                -- 退款原因
    notify_url TEXT,                            -- 退款结果通知地址，可为空
    amount_refund INTEGER NOT NULL,             -- 退款金额（分）
    amount_total INTEGER NOT NULL,              -- 原订单总金额（分）
    amount_payer_total INTEGER NOT NULL,        -- 用户实付金额（分）
    amount_payer_refund INTEGER NOT NULL,       -- 用户实退金额（分）
    currency TEXT NOT NULL,                     -- 币种，CNY
    status TEXT NOT NULL,                       -- 退款状态：PROCESSING / SUCCESS / ABNORMAL / CLOSED
    success_time TEXT,                          -- 退款成功时间（ISO-8601 东八区）
    rule_snapshot TEXT NOT NULL,                -- 退款提交时规则快照 JSON
    create_time INTEGER NOT NULL,               -- 创建时间（UTC 毫秒）
    update_time INTEGER NOT NULL,               -- 更新时间（UTC 毫秒）
    UNIQUE (mch_id, out_refund_no)
);

CREATE INDEX IF NOT EXISTS idx_refund_project ON refund (project_id);
CREATE INDEX IF NOT EXISTS idx_refund_trade ON refund (mch_id, out_trade_no);

-- 通知投递任务（一次业务通知对应一条任务，重复通知创建新任务并复用 notification_id）
CREATE TABLE IF NOT EXISTS notify_task (
    id TEXT PRIMARY KEY,                        -- 任务主键，也是控制面的 callbackId
    notification_id TEXT NOT NULL,              -- 通知报文 id（重试/重复通知复用）
    project_id TEXT NOT NULL,                   -- 所属项目
    mch_id TEXT NOT NULL,                       -- 商户号
    biz_type TEXT NOT NULL,                     -- 业务类型：PAY / REFUND
    out_trade_no TEXT NOT NULL,                 -- 商户订单号
    out_refund_no TEXT,                         -- 商户退款单号（退款通知）
    notify_url TEXT NOT NULL,                   -- 通知地址
    event_type TEXT NOT NULL,                   -- 事件类型：TRANSACTION.SUCCESS / REFUND.*
    resource_status TEXT,                       -- 退款通知对应的退款状态
    status TEXT NOT NULL,                       -- 任务状态：PENDING / SENDING / SUCCESS / EXHAUSTED / FAILED
    tamper TEXT NOT NULL,                       -- 篡改模式：none / signature / body / amount
    max_attempts INTEGER NOT NULL,              -- 最大尝试次数
    attempts INTEGER NOT NULL,                  -- 已尝试次数
    next_run_at INTEGER NOT NULL,               -- 下次执行时间（UTC 毫秒）
    rule_snapshot TEXT NOT NULL,                -- 通知规则快照 JSON
    duplicate_of TEXT,                          -- 重复通知来源任务
    create_time INTEGER NOT NULL,               -- 创建时间（UTC 毫秒）
    update_time INTEGER NOT NULL                -- 更新时间（UTC 毫秒）
);

CREATE INDEX IF NOT EXISTS idx_notify_task_due ON notify_task (status, next_run_at);
CREATE INDEX IF NOT EXISTS idx_notify_task_trade ON notify_task (project_id, out_trade_no);

-- 通知投递尝试明细
CREATE TABLE IF NOT EXISTS notify_attempt (
    id TEXT PRIMARY KEY,                        -- 尝试主键
    task_id TEXT NOT NULL,                      -- 所属通知任务
    project_id TEXT NOT NULL,                   -- 所属项目
    attempt_no INTEGER NOT NULL,                -- 尝试序号（从 1 开始）
    url TEXT NOT NULL,                          -- 请求地址
    request_headers TEXT NOT NULL,              -- 请求头 JSON
    request_body TEXT NOT NULL,                 -- 请求体原始文本
    http_status INTEGER,                        -- 响应 HTTP 状态码
    response_body TEXT,                         -- 响应体
    duration_ms INTEGER NOT NULL,               -- 耗时（毫秒）
    error_message TEXT,                         -- 错误信息
    create_time INTEGER NOT NULL,               -- 创建时间（UTC 毫秒）
    FOREIGN KEY (task_id) REFERENCES notify_task (id)
);

CREATE INDEX IF NOT EXISTS idx_notify_attempt_task ON notify_attempt (task_id);

-- 场景规则（项目 + 商户 + 单号前缀，prefix 为空串表示商户默认规则）
CREATE TABLE IF NOT EXISTS rule (
    id TEXT PRIMARY KEY,                        -- 规则主键
    project_id TEXT NOT NULL,                   -- 所属项目
    mch_id TEXT NOT NULL,                       -- 商户号
    prefix TEXT NOT NULL DEFAULT '',            -- 单号前缀，空串表示商户默认
    config_json TEXT NOT NULL,                  -- 规则配置 JSON
    create_time INTEGER NOT NULL,               -- 创建时间（UTC 毫秒）
    update_time INTEGER NOT NULL,               -- 更新时间（UTC 毫秒）
    UNIQUE (project_id, mch_id, prefix)
);

-- 人工操作审计
CREATE TABLE IF NOT EXISTS audit_event (
    id TEXT PRIMARY KEY,                        -- 审计主键
    project_id TEXT NOT NULL,                   -- 所属项目
    operation TEXT NOT NULL,                    -- 操作类型
    target TEXT,                                -- 目标单号或对象
    detail TEXT,                                -- 请求参数 JSON
    create_time INTEGER NOT NULL                -- 创建时间（UTC 毫秒）
);

CREATE INDEX IF NOT EXISTS idx_audit_event_project ON audit_event (project_id, create_time);
