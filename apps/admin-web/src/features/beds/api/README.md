# 床位可视化接口

`beds.ts` 保持现有后端契约与权限不变，统一通过 `shared/api/http` 访问同源 Java 服务。

| 能力 | 方法与路径 |
| --- | --- |
| 授权入住布局 | `GET /bed-layout` |
| 纯设施结构 | `GET /bed-structure` |
| 新增楼栋 | `POST /buildings`，字段 `name`、`code`、可选 `sortOrder` |
| 新增楼层 | `POST /floors`，字段 `buildingId`、`name`、`floorNo` |
| 新增房间 | `POST /rooms`，字段 `floorId`、`name`、`roomNo`、可选 `roomType` |
| 新增床位 | `POST /beds`，字段 `roomId`、`bedNo` |
| 启停床位 | `PATCH /beds/{id}`，请求体只含 `status` |
| 空闲床位选项 | `GET /beds/available` |
| 入住 | `POST /admissions`，字段 `residentId`、`bedId`、可选 `note` |
| 转床 | `POST /admissions/{id}/transfer`，字段 `bedId`、可选 `reason` |
| 退住 | `POST /admissions/{id}/discharge`，请求体只含可选 `note` |

布局中的全空 `occupancy` 表示已占用但老人信息超出当前数据范围；前端不得据此查询或推断老人身份。
