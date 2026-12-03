# 必需初始数据

计划文件：roles_permissions.sql、care_item_dictionary.sql、assessment_template_draft.sql。

角色权限可初始化；护理字典和评估模板需业务确认后才能标记正式可用。首个管理员通过一次性初始化流程创建，不写固定默认密码。初始化脚本可重入，不能重置现有密码或覆盖用户已修改数据。
