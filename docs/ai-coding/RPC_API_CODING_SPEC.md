# RPC API 协作规范

## 契约归属

- 跨服务 Dubbo RPC 接口、DTO、枚举和值对象统一维护在同级 `../rpc-api`。
- 当前服务只实现或调用 `rpc-api` 中的契约，不在本仓库复制接口和 DTO。
- `utils` 只提供 Dubbo 上下文透传、公共配置、公共工具和中间件适配，不维护业务 RPC 契约。

## 当前服务角色

- `message` 是消息服务 consumer，可以用 `@DubboReference` 调用 `rpc-api` 中的契约。
- consumer 不依赖 provider 服务源码，不复制 provider 内部实体。
- 本地验证接口必须标明测试用途，避免误认为正式业务 API。

## 依赖和 CI

- Gradle 依赖使用 `implementation "com:rpc-api:${rpcApiVersion}"`。
- 本地联调前先在 `../rpc-api` 执行 `./gradlew publishToMavenLocal`。
- CI 必须先 checkout `sunkailun1992/rpc-api` 并 `publishToMavenLocal`，再编译本服务。
- 修改 RPC 契约时，至少同步编译 `../rpc-api`、provider 和当前 consumer。

## 上下文

- 登录用户、租户、数据源、Seata XID、请求 ID、版本号、流量泳道等横切上下文优先由 Dubbo attachment/filter 透传。
- 确实作为业务查询条件的字段可以保留在接口参数中，例如显式查询指定租户用户。

## 熔断、并发上限与提供方异常（utils 2.5.0 起）

- 本服务的 Dubbo 调用（`@DubboReference` 与 utils 取业务上下文的引用）由 utils 自动加熔断与并发上限，不用逐个改引用：按“接口 + 泳道”各一个熔断，每个接口、每个泳道同时最多 50 个同步调用；开关与阈值在 Nacos `traffic-governance.yaml` 的 `fleet.resilience`。规则见 utils `docs/ai-coding/RPC_API_CODING_SPEC.md`「熔断与并发上限（2.5.0 起）」。
- 被拒的调用不发出，调用方收到 Triple 状态 `RESOURCE_EXHAUSTED` 的 `RpcException`，统一重试不再重试。调用点按 `RuntimeException` 或 `RpcException` 处理，不要再包一层重试。
- 提供方抛的异常经 utils 出口整形，本服务只拿到 `RpcException`（码和消息）、状态异常或一句固定的 `RuntimeException`，原异常只在提供方日志里（提供方挂了 OTel agent 时带 trace_id）。要按失败种类分别处理时，让提供方用返回值字段或 `RpcException` 的码表达，不要依赖异常类名或消息。
