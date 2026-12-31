# 数字衣橱后端（digital-wardrobe-server）

Spring Boot 3 + MyBatis-Plus + MySQL 8，Java 21。覆盖用户、衣物、搭配推荐、模拟试穿四个子系统，对外提供无状态 Bearer 令牌接口，可本地运行，也可容器化部署到云托管。

## 目录结构

```
src/main/java/com/digitalwardrobe/
  common/        统一返回 Result、错误码、BizException、全局异常处理、登录拦截器与 UserContextHolder
  config/        Web / MyBatis-Plus / 属性配置
  controller/    UserController、ClothingController、RecommendationController、TryOnController
  dto/           UserDtos、ClothingDtos、RecommendDtos、TryOnDtos（请求/响应对象）
  entity/        18 张表对应的实体
  mapper/        MyBatis-Plus Mapper
  service/       四个子系统的 Service 接口与 impl 实现
  client/        跨子系统调用（UserClient、RecommendClient、ClothingClient）
  external/      外部服务：微信登录、和风天气（JWT EdDSA）、百炼视觉识别、AI 试衣、对象存储
src/main/resources/
  application.yml            配置（支持环境变量与项目根目录 .env）
  db/                        可移植的建表与种子 SQL（MySQL 8）
```

## 数据库初始化

- 方式一：`docker compose up -d mysql`，挂载 `src/main/resources/db` 自动执行建表与种子数据（10 个品类、91 个子类共 101 个标签，18 个颜色，4 个季节，16 个城市与认证方式）。新增的 `03-upgrade-tags-10-categories.sql` 可对已有旧字典的库重复执行：按名称把旧子类映射到新品类/子类、清理旧子类、迁移搭配部位并刷新历史推荐单品名称。
- 方式二：已有 MySQL 8 实例时，按文件名顺序执行 `src/main/resources/db/*.sql`。
- 默认库名 `digital_wardrobe`，连接参数可用 `DB_HOST / DB_PORT / DB_NAME / DB_USERNAME / DB_PASSWORD` 覆盖。

## 配置

复制 `.env.example` 为 `.env` 并填写（`.env` 与 `secrets/` 不入库）。应用启动时读取项目根目录 `.env`，已存在的系统环境变量优先。

| 变量 | 说明 |
|---|---|
| `SERVER_PORT` | 服务端口，默认 8080 |
| `DB_HOST / DB_PORT / DB_NAME / DB_USERNAME / DB_PASSWORD` | 数据库连接 |
| `SESSION_TTL_HOURS` | 登录会话有效期（小时），默认 168 |
| `APP_SIGN_SECRET` | 照片访问地址签名密钥，生产环境务必更换 |
| `DEV_STUB_ENABLED` | `true` 时外部服务走本地模拟（微信、天气、识别、试穿），默认 `false` 走真实接口 |
| `WECHAT_APP_ID / WECHAT_APP_SECRET` | 微信小程序登录（`jscode2session`） |
| `QWEATHER_API_HOST / QWEATHER_KEY_ID / QWEATHER_DEV_ID / QWEATHER_PROJECT_ID / QWEATHER_PRIVATE_KEY_PATH` | 和风天气 JWT EdDSA 凭据 |
| `DASHSCOPE_API_KEY / DASHSCOPE_BASE_URL / BAILIAN_VISION_MODEL / BAILIAN_TRYON_MODEL` | 阿里云百炼：视觉模型 `qwen4-max` 做属性识别；试穿模型 `qwen-image-2.1-turbo` 做 AI 试衣 |
| `STORAGE_TYPE / STORAGE_LOCAL_DIR` | 存储类型：本地开发用 `local`；云端用 `cos` 持久化到腾讯云 COS |
| `STORAGE_PUBLIC_BASE_URL` | 本地存储方案下外部服务访问照片的公网前缀（COS 方案使用临时签名地址，可不填） |
| `STORAGE_COS_SECRET_ID / STORAGE_COS_SECRET_KEY / STORAGE_COS_REGION / STORAGE_COS_BUCKET` | `STORAGE_TYPE=cos` 时必填；密钥只放云端环境变量，不入库、不提交 |
| `ACCESS_URL_TTL_SECONDS` | 照片临时访问地址有效期（秒），默认 600，超过 600 按 600 处理 |

## 构建与运行

```powershell
# 打包（本机 Maven Central 受限时使用随附的 maven-settings.xml）
$env:MAVEN_OPTS="-Duser.language=en -Duser.country=US"
mvn -s maven-settings.xml -DskipTests package

# 真实外部服务模式（读取 .env）
.\run-local.ps1

# 本地模拟模式（无需外部凭据，便于前端联调）
.\run-local.ps1 -DevStub
```

启动后监听 `http://127.0.0.1:8080`，日志输出到标准输出（云托管可直接采集）。登录、照片访问地址等无需令牌，其余接口需要 `Authorization: Bearer <token>`。

## 外部服务说明

- **微信登录**：`/user/login` 用 `tempCredential`（`wx.login` 的 code）调用 `jscode2session` 换取 openid；真机/开发者工具的真实 code 才能换取成功。
- **和风天气**：先按城市 ID 调 Geo 接口取经纬度，再并发拉取当日天气实况与预报；请求头带 `Accept-Encoding: gzip` 并手动解压；失败按契约返回 `4301` 及 `retryable`。
- **百炼视觉识别**：上传照片后调用 `qwen4-max`（OpenAI 兼容接口 `POST {DASHSCOPE_BASE_URL}/compatible-mode/v1/chat/completions`）输出品类、子类、颜色、季节建议，识别失败不阻断手工填写。
- **AI 试衣**：`qwen-image-2.1-turbo` 走 DashScope 多模态生成同步接口（`POST {DASHSCOPE_BASE_URL}/api/v1/services/aigc/multimodal-generation/generation`），输入衣物图、人物照与试穿指令，同步返回结果图临时地址（`output.choices[0].message.content[].image`，24 小时有效，需及时下载转存）。对外仍保留 `createTryOnTask` / `getTryOnTask` 异步任务接口与七个中文状态，由适配层在后台调用同步接口并写回本地任务状态（适配层任务号写入 `external_task_id`，超时进入状态待确认、不自动重提；详见 `docs/外部服务接入说明.md` 5.2）。
- **对象存储**：`ObjectStorage` 接口隔离，`local` 写本地目录，`cos` 写腾讯云 COS（数据库仍只保存 `originalKey` / `thumbnailKey`，访问地址按需临时签名，有效期不超过 10 分钟）。业务代码不感知具体存储实现。
- **开发模拟（DEV_STUB_ENABLED=true）**：微信按 code 哈希生成 openid，天气生成合成数据，识别按文件名/哈希给建议；试穿按方案 A 在后台立即返回成功并生成占位 PNG（`stub://placeholder/{requestId}`），另支持按 `requestId` 前缀触发异常路径：`stub-quota-` 额度不足、`stub-fail-` 生成失败、`stub-slow-` 超过 25 秒迟到成功、`stub-slowfail-` 超过 25 秒迟到失败、`stub-invalid-` 结果图无效、`stub-savefail-` 转存前两次失败，便于无额度消耗地联调状态机。

## 返回约定

- 成功：`{"code":1,"msg":"success","data":...}`
- 失败仍返回 HTTP 200，`code` 为业务错误码：`2001` 输入有误、`2002` 子类与品类不匹配、`2003` 批量超 50 件、`3001` 数据错误、`3002` 版本冲突、`3003` 撤销超时、`4001` 外部服务不可用、`4002` 上传失败、`4301` 天气不可用、`4401/4402/4403` 试穿失败/确认中/保存失败、`5001` 未登录、`5002` 会话失效、`5003` 无权访问、`6001` 系统错误。

## 容器化部署

```bash
docker build -t digital-wardrobe-server .
docker run -p 8080:8080 --env-file .env digital-wardrobe-server
```

- `Dockerfile` 为多阶段构建：Maven + JDK 21 编译打包，运行时镜像只包含 JRE 21 与可执行 jar；不依赖本机预打包的 `target/*.jar`。
- 镜像仅包含 JRE 21 与可执行 jar，日志直接打到 stdout；`/actuator/health` 提供健康检查。
- 会话与照片访问地址均为无状态签名，可直接部署多实例。
- 云端需要提供可访问的 MySQL 8 和持久化对象存储：推荐 `STORAGE_TYPE=cos` 并配置 `STORAGE_COS_*`，照片不再依赖容器本地目录。
- 微信云托管部署时，小程序 `utils/config.js` 切换 `mode: 'cloud'`、填写 `cloudEnv` 和 `publicBaseUrl`；普通业务请求走 `wx.cloud.callContainer`，照片上传走 `publicBaseUrl` 的 multipart 接口。云托管服务名填 `wardrobe-server`（服务名最多 20 个字符），与 `cloudService` 保持一致。
- 先用 `DEV_STUB_ENABLED=true` 验证登录、首页、衣橱、上传、推荐和试穿链路；真实模式再配置外部服务凭据。

## 测试

- 单元测试（识别结果解析与标签字典映射、试穿本地任务号与错误码映射）：`mvn -s maven-settings.xml test`（14 项）。
- 推荐规则：按 10 个品类枚举「上装 + 裤装/裙装 + 鞋履」与「连体装 + 鞋履」两类基本组合，低温（`temp < 18`）外套可选、`temp < 10` 有外套时必选；失败响应 `data.field="wardrobe"`，`data.reason` 为 `WARDROBE_INCOMPLETE` / `NO_MATCHING_ITEMS` / `ALL_COMBINATIONS_REJECTED`，并附带 `ownedCounts`、`missingCategories`、`unavailableCategories`、`season`、`minTempC`、`occasion`。
- 开发期端到端冒烟脚本位于 `C:\Users\duby0\AppData\Local\Temp\opencode\smoke.py`（模拟模式 83 项检查）、`tryon_planA_test.py`（试穿方案 A 状态机 17 项：额度不足、生成失败、结果拒绝、待保存重试、25 秒状态待确认与迟到回填）、`tryon_busy_test.py`（后台队列占满降级 6 项）与 `real_test.py`（真实天气/登录路径核验），不属于工程源码。
