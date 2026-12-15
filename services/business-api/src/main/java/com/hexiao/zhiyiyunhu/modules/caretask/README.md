# 护理任务生成与执行

按老人维度串行生成、dedup 唯一键兜底；任务派生复核老人仍 ACTIVE、计划仍 ACTIVE、项目启用及护理员仍有分配。跨模块只通过 CarePlanApi、ResidentAccessApi 和 IdentityApi，不直接访问其他模块 Mapper。任务变更与受控审计同事务。
