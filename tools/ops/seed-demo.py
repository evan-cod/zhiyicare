"""向本地验证栈的 MySQL 直接写入一套合成演示数据，供页面展示。

这是开发用脚本，不属于业务链路：正常运行时的业务写入仍只由 Java 服务完成。
脚本全部使用合成数据（虚构姓名、电话与指标），可直接删除重建。

用法：
    python3 tools/ops/seed-demo.py            # 写入
    python3 tools/ops/seed-demo.py --check    # 只统计行数

幂等：演示老人使用固定主键 101–116 与档案号 ZY<日期>0101… 写入；
若检测到任一演示档案已存在，脚本不重复插入，直接退出。
"""
import argparse
import hashlib
import json
import subprocess
import sys
from datetime import datetime, timedelta, timezone

MYSQL_CONTAINER = 'zhiyiyunhu-verify-mysql-1'
BUSINESS_CONTAINER = 'zhiyiyunhu-verify-business-api-1'
DB = 'zhiyiyunhu'
TODAY = datetime.now(timezone.utc).date()
NOW = datetime.now(timezone.utc).replace(tzinfo=None)

# ---------- 合成演示数据 ----------

RESIDENTS = [
    # id, name, gender, birth, careLevel, phone, contact, relation, health, allergy
    (101, '陈桂兰', 'FEMALE', '1938-04-12', 'HIGH', '13800010001', '陈立新', '儿子',
     '高血压十余年，2 型糖尿病，每日监测血压与血糖。', '青霉素过敏'),
    (102, '王德福', 'MALE', '1941-09-03', 'HIGH', '13800010002', '王琳', '女儿',
     '冠心病，轻度认知障碍，夜间偶有游走，需防跌倒。', None),
    (103, '李秀珍', 'FEMALE', '1945-11-20', 'MEDIUM', '13800010003', '李强', '儿子',
     '双膝骨关节炎，行动缓慢，沐浴需协助。', '磺胺类过敏'),
    (104, '张建国', 'MALE', '1947-02-18', 'MEDIUM', '13800010004', '张敏', '女儿',
     '原发性高血压，服药依从性一般，需提醒。', None),
    (105, '刘淑芬', 'FEMALE', '1950-06-30', 'LOW', '13800010005', '刘洋', '孙子',
     '白内障术后恢复良好，可自主活动。', None),
    (106, '赵长海', 'MALE', '1943-12-05', 'HIGH', '13800010006', '赵红', '女儿',
     '脑梗后遗症，左侧肢体无力，吞咽困难，进食需半卧位并观察呛咳。', None),
    (107, '孙玉梅', 'FEMALE', '1949-07-14', 'MEDIUM', '13800010007', '孙涛', '儿子',
     '2 型糖尿病，足部感觉减退，需每日检查足部皮肤。', None),
    (108, '周国华', 'MALE', '1946-03-22', 'MEDIUM', '13800010008', '周婷', '女儿',
     '慢阻肺，晨起痰多，活动后气促，需协助翻身拍背。', None),
    (109, '吴春英', 'FEMALE', '1952-08-09', 'LOW', '13800010009', '吴磊', '儿子',
     '骨质疏松，医生建议适度散步与日照。', None),
    (110, '郑文明', 'MALE', '1944-05-16', 'HIGH', '13800010010', '郑欣', '女儿',
     '帕金森病，步态不稳，起坐需搀扶，进食缓慢。', None),
    (111, '冯秀云', 'FEMALE', '1940-10-27', 'MEDIUM', '13800010011', '冯浩', '儿子',
     '高血压，长期失眠，情绪易波动，需关注睡眠。', None),
    (112, '何志强', 'MALE', '1951-01-08', 'LOW', '13800010012', '何蕾', '女儿',
     '腰椎间盘突出，避免弯腰提重物。', None),
    (113, '许桂香', 'FEMALE', '1948-12-24', 'MEDIUM', '13800010013', '许凯', '儿子',
     '阿尔茨海默病早期，近期记忆减退，需重复提醒。', None),
    (114, '马长青', 'MALE', '1939-05-30', 'HIGH', '13800010014', '马宁', '儿子',
     '慢性心力衰竭，控制饮水量，观察双下肢水肿。', None),
    (115, '朱玉兰', 'FEMALE', '1946-08-16', 'LOW', '13800010015', '朱峰', '儿子',
     '类风湿关节炎，晨僵明显，需协助热敷。', None),
    (116, '胡明远', 'MALE', '1953-04-02', 'LOW', '13800010016', '胡静', '女儿',
     '双耳听力下降，沟通需靠近并放慢语速。', None),
]

CARE_ITEMS = [
    ('VITAL_SIGN', '生命体征监测', '测量体温、脉搏、呼吸、血压并记录，异常及时上报。'),
    ('MED_REMIND', '服药提醒', '按医嘱提醒并协助服药，核对姓名、药名、剂量与时间。'),
    ('FEED_ASSIST', '协助进食', '协助摆位、送餐，观察吞咽与呛咳情况。'),
    ('ORAL_CARE', '口腔护理', '早晚清洁口腔，检查口腔黏膜与义齿佩戴情况。'),
    ('BODY_TURN', '协助翻身拍背', '卧床老人每两小时翻身一次，拍背促进排痰。'),
    ('SKIN_CARE', '皮肤与压疮护理', '检查受压部位皮肤，保持清洁干燥，必要时更换体位。'),
    ('BATH_ASSIST', '协助沐浴', '协助淋浴或擦浴，注意防滑、水温与保暖。'),
    ('WALK_COMPANION', '散步与活动陪伴', '陪同户外或走廊散步，观察步态与疲劳程度。'),
]

# 护理等级 → 计划项目（项目编码, 频次, 时间段）。编码在运行时解析为实际 id，
# 因为同一编码可能已由其他验证数据建立过。
PLAN_ITEMS = {
    'HIGH': [('VITAL_SIGN', '每日两次', '08:00,20:00'), ('MED_REMIND', '每日三次', '07:30,12:30,18:30'),
             ('FEED_ASSIST', '每日三次', '07:30,11:30,17:30'), ('BODY_TURN', '每日两次', '10:00,22:00'),
             ('SKIN_CARE', '每日一次', '15:00')],
    'MEDIUM': [('VITAL_SIGN', '每日一次', '08:00'), ('MED_REMIND', '每日两次', '07:30,18:30'),
               ('WALK_COMPANION', '每日一次', '16:00')],
    'LOW': [('VITAL_SIGN', '每日一次', '08:00'), ('WALK_COMPANION', '每日一次', '09:30')],
}

BUILDINGS = [
    # id, name, code, floors: (floorId, floorNo, name, rooms: (roomId, roomNo, name, type, beds))
    (101, '颐养楼', 'YY', [
        (1011, 1, '一层', [
            (10111, '101', '双人间', 'DOUBLE', ['1床', '2床']),
            (10112, '102', '双人间', 'DOUBLE', ['1床', '2床']),
            (10113, '103', '三人间', 'MULTI', ['1床', '2床', '3床'])]),
        (1012, 2, '二层', [
            (10121, '201', '双人间', 'DOUBLE', ['1床', '2床']),
            (10122, '202', '单人间', 'SINGLE', ['1床']),
            (10123, '203', '三人间', 'MULTI', ['1床', '2床', '3床'])]),
        (1013, 3, '三层', [
            (10131, '301', '双人间', 'DOUBLE', ['1床', '2床']),
            (10132, '302', '双人间', 'DOUBLE', ['1床', '2床']),
            (10133, '303', '三人间', 'MULTI', ['1床', '2床', '3床'])]),
    ]),
    (102, '康护楼', 'KH', [
        (1021, 1, '一层', [
            (10211, '101', '三人间', 'MULTI', ['1床', '2床', '3床']),
            (10212, '102', '三人间', 'MULTI', ['1床', '2床', '3床'])]),
        (1022, 2, '二层', [
            (10221, '201', '双人间', 'DOUBLE', ['1床', '2床']),
            (10222, '202', '三人间', 'MULTI', ['1床', '2床', '3床']),
            (10223, '203', '双人间', 'DOUBLE', ['1床', '2床'])]),
    ]),
]

# 停用床位（房间 id, 床号）
DISABLED_BEDS = {(10133, '3床'), (10223, '2床')}

KNOWLEDGE = [
    ('老年人跌倒风险评估与预防规范', 'SOP', '入住评估与日常巡视中的跌倒风险识别、分级与预防措施。',
     '''一、目的
规范机构内老年人跌倒风险评估与预防，降低跌倒发生率及二次伤害。

二、适用范围
全机构在住老人，重点关注高龄、步态不稳、服用镇静或降压药物、既往有跌倒史的老人。

三、风险评估
1. 入住 24 小时内完成首次跌倒风险评估，此后每季度复评一次。
2. 评估项目包括步态与平衡、视力、用药情况、认知状态、既往跌倒史、环境因素。
3. 评估结论分为低危、中危、高危三级，结果记入老人档案并同步护理计划。

四、预防措施
1. 高危老人在床头悬挂醒目标识，床位尽量靠近卫生间。
2. 卧室与卫生间保持夜灯开启，地面保持干燥，通道不堆放杂物。
3. 起床遵循三个 30 秒：醒后卧床 30 秒、坐起 30 秒、站立 30 秒。
4. 下肢无力的老人由护理员搀扶或使用助行器，禁止独自如厕。
5. 沐浴时使用防滑垫与沐浴椅，水温不超过 42 摄氏度。

五、跌倒后的处理
1. 立即评估意识、呼吸与疼痛部位，禁止随意搬动疑似骨折者。
2. 报告护理主管并联系家属，必要时呼叫急救。
3. 24 小时内完成事件记录与原因分析，修订护理计划中的预防措施。'''),
    ('压疮风险评估与护理规范', 'SOP', 'Braden 评估、翻身周期、皮肤观察与上报要求。',
     '''一、风险识别
卧床、坐轮椅、失禁、营养状况差、意识障碍的老人属于压疮高危人群。

二、评估
1. 入住时与病情变化时进行 Braden 压疮风险评估。
2. 评分低于 12 分列为高危，12 至 16 分为中危，高于 16 分为低危。
3. 高危老人每班交接时检查受压部位皮肤。

三、护理措施
1. 卧床老人每两小时翻身一次，翻身时避免拖、拉、拽。
2. 骶尾部、足跟、肩胛部等骨突部位使用减压垫或气垫床。
3. 保持皮肤清洁干燥，失禁老人及时更换并涂抹保护剂。
4. 每日观察皮肤颜色、温度与完整性，发现发红不退、水泡或破溃立即上报。
5. 加强营养支持，保证优质蛋白与水分摄入。

四、上报与记录
1. 新发压疮或压疮加重必须在 2 小时内报告护理主管。
2. 记录部位、面积、分期、渗液情况与采取的护理措施。
3. 护理主管调整护理计划，并通知家属。'''),
    ('口服给药核对与协助规范', 'SOP', '发药前的三查七对、协助服药与异常观察。',
     '''一、基本原则
1. 所有口服药物由护理员按医嘱提醒并协助服用，不得擅自增减剂量或停药。
2. 严格执行三查七对：查药物、查剂量、查时间；对姓名、床号、药名、剂量、浓度、用法、时间。

二、发药流程
1. 发药前核对老人姓名与床头卡，再次确认药名与剂量。
2. 使用专用药杯，不同老人药物分开放置，禁止混放。
3. 协助老人取坐位或半卧位，用温水送服，吞咽困难者遵医嘱将药物研碎。
4. 观察服药过程，确认药物已咽下后再离开。
5. 服药后 30 分钟内不安排平卧，防止呛咳与反流。

三、异常处理
1. 发现漏服、错服或老人拒服，立即报告护理主管并记录。
2. 出现皮疹、呕吐、意识改变等疑似药物不良反应，立即停止给药并上报。
3. 所有给药记录当日完成，不得事后补记。'''),
    ('吞咽障碍老人进食照护规范', 'SOP', '进食体位、食物性状、进食速度与呛咳处理。',
     '''一、适用对象
脑卒中后遗症、帕金森病、认知障碍等存在吞咽困难的老人。

二、进食前准备
1. 确认老人意识清醒，协助排痰与口腔清洁。
2. 取坐位或床头抬高至少 45 度的半卧位，头略前倾。
3. 根据吞咽评估结论选择糊状、软食或半流质食物，避免干硬与黏性食物。

三、进食过程
1. 每次入口量约一勺，确认咽下后再喂下一口。
2. 进食速度宜慢，全程不催促、不交谈分心。
3. 观察有无呛咳、声音嘶哑、流涎或食物残留口腔。
4. 进食后保持坐位 30 分钟，禁止立即平卧。

四、呛咳与窒息处理
1. 发生呛咳立即停止进食，协助老人低头弯腰咳嗽。
2. 出现面色发绀、无法发声等窒息表现，立即采用海姆立克急救法并呼叫支援。
3. 事件后 24 小时内完成记录，并报告护理主管调整进食方案。'''),
    ('生命体征监测与异常上报流程', 'SOP', '测量频次、正常范围、异常分级与上报路径。',
     '''一、测量频次
1. 新入住老人连续三天每日测量两次。
2. 在住老人每日测量一次，慢性病患者遵医嘱增加频次。

二、正常范围参考
1. 体温 36 至 37.2 摄氏度。
2. 脉搏 60 至 100 次每分钟。
3. 呼吸 16 至 20 次每分钟。
4. 血压收缩压 90 至 140 毫米汞柱，舒张压 60 至 90 毫米汞柱。

三、异常分级
1. 轻度异常：超出参考范围但老人无明显不适，记录后加强观察，下一班复测。
2. 中度异常：体温超过 38.5 摄氏度、血压超过 160/100 或低于 90/60，报告护理主管。
3. 重度异常：意识改变、胸痛、呼吸困难、血压超过 180/110，立即报告并联系家属，必要时呼叫急救。

四、记录要求
1. 测量结果当场记录，注明测量时间与部位。
2. 异常值必须附处理措施与复测结果。
3. 交接班时重点交接当日异常老人。'''),
    ('消防安全与应急疏散制度', 'REGULATION', '用火用电管理、疏散路线与演练要求。',
     '''一、用火用电管理
1. 老人房间禁止使用电热毯、电炉等大功率电器。
2. 禁止卧床吸烟，走廊与房间不得堆放易燃物。
3. 每日巡查插座、线路与消防通道，发现隐患立即整改。

二、消防设施
1. 灭火器、消火栓每月检查一次，确保压力正常、通道畅通。
2. 疏散指示标志与应急照明保持完好，夜间可见。

三、应急疏散
1. 每半年组织一次消防演练，全体护理员必须参加。
2. 火灾发生时先报警、再疏散，优先转移卧床与行动不便老人。
3. 疏散时用湿毛巾捂住口鼻，低姿沿疏散通道撤离，禁止乘坐电梯。
4. 撤离后在各楼层集合点清点人数，向现场指挥报告。

四、责任分工
护理主管担任楼层疏散指挥，护理员按两人一组负责房间清点与转移，前台负责对外联络。'''),
    ('护理员交班与记录书写培训', 'TRAINING', '交班内容、记录规范与常见错误。',
     '''一、交班内容
1. 当班老人的人数、在住与外出情况。
2. 新入住、退住、转床与病情变化的老人。
3. 未完成任务、待观察事项与已上报的异常。
4. 药品、物品与钥匙的交接。

二、记录书写规范
1. 记录必须真实、及时、准确，使用规范医学术语。
2. 每条记录注明日期、时间、观察内容与处理措施。
3. 禁止使用“正常”“无异常”代替具体观察结果。
4. 修改记录时应划线并签名，不得涂改或撕页。

三、常见错误
1. 事后补记，时间与实际不符。
2. 只写结果不写措施，无法追溯处理过程。
3. 使用模糊描述，如“精神差”，未说明具体表现。

四、考核
新入职护理员完成培训后由护理主管考核，考核合格方可独立值班；每年复训一次。'''),
]

REPORTS = [
    dict(id=601, resident=101, title='血常规与生化复查报告', execution='SUCCEEDED', review='CONFIRMED',
         manual='两周前社区体检提示血糖偏高，今日复查空腹血糖与糖化血红蛋白，老人自述近一周口干、夜尿增多。',
         metrics=[{'name': '空腹血糖', 'rawValue': '8.9', 'unit': 'mmol/L', 'referenceText': '3.9-6.1'},
                  {'name': '糖化血红蛋白', 'rawValue': '7.8', 'unit': '%', 'referenceText': '4.0-6.0'},
                  {'name': '血红蛋白', 'rawValue': '112', 'unit': 'g/L', 'referenceText': '115-150'},
                  {'name': '肌酐', 'rawValue': '96', 'unit': 'umol/L', 'referenceText': '41-81'}],
         summary='空腹血糖与糖化血红蛋白均高于参考区间，提示近期血糖控制不佳；血红蛋白轻度偏低，肌酐略高。'
                 '建议复核用药依从性并复测肾功能，通知家属陪同复诊。',
         abnormal=[{'name': '空腹血糖', 'rawValue': '8.9', 'unit': 'mmol/L', 'referenceText': '3.9-6.1', 'note': '高于参考上限'},
                   {'name': '糖化血红蛋白', 'rawValue': '7.8', 'unit': '%', 'referenceText': '4.0-6.0', 'note': '提示近三个月血糖控制不佳'},
                   {'name': '肌酐', 'rawValue': '96', 'unit': 'umol/L', 'referenceText': '41-81', 'note': '轻度升高，建议复测'}],
         review_decision='CONFIRMED', review_comment='已与家属沟通，安排下周复诊，护理计划中增加血糖监测频次。'),
    dict(id=602, resident=102, title='心电图与心肌酶检查报告', execution='SUCCEEDED', review='PENDING',
         manual='老人晨起诉胸闷，休息后缓解，无放射痛，测量血压 148/86，心率 88 次每分。',
         metrics=[{'name': '肌钙蛋白', 'rawValue': '0.02', 'unit': 'ng/mL', 'referenceText': '<0.04'},
                  {'name': 'CK-MB', 'rawValue': '18', 'unit': 'U/L', 'referenceText': '0-25'}],
         summary='心电图提示窦性心律、偶发房性早搏，心肌酶谱在参考区间内，暂未见急性心肌损伤证据。'
                 '建议继续观察胸闷发作频率并记录诱因。',
         abnormal=[{'name': '心律', 'rawValue': '偶发房性早搏', 'unit': '', 'referenceText': '窦性心律', 'note': '建议动态观察'}]),
    dict(id=603, resident=103, title='年度体检报告', execution='SUCCEEDED', review='PENDING',
         manual='年度体检，老人一般情况良好，双膝活动时疼痛，评分 4 分。',
         metrics=[{'name': '总胆固醇', 'rawValue': '6.4', 'unit': 'mmol/L', 'referenceText': '<5.2'},
                  {'name': '低密度脂蛋白', 'rawValue': '4.1', 'unit': 'mmol/L', 'referenceText': '<3.4'},
                  {'name': '尿酸', 'rawValue': '452', 'unit': 'umol/L', 'referenceText': '155-357'}],
         summary='血脂与尿酸偏高，膝关节退行性改变。建议低嘌呤低脂饮食、控制体重，疼痛明显时减少负重活动并复诊。',
         abnormal=[{'name': '总胆固醇', 'rawValue': '6.4', 'unit': 'mmol/L', 'referenceText': '<5.2', 'note': '升高'},
                   {'name': '低密度脂蛋白', 'rawValue': '4.1', 'unit': 'mmol/L', 'referenceText': '<3.4', 'note': '升高'},
                   {'name': '尿酸', 'rawValue': '452', 'unit': 'umol/L', 'referenceText': '155-357', 'note': '升高'}]),
    dict(id=604, resident=106, title='吞咽功能评估报告', execution='SUCCEEDED', review='NEEDS_MORE_INPUT',
         manual='近一周进食时偶有呛咳，进食时间延长，体重较上月下降 1.2 公斤。',
         metrics=[{'name': '体重', 'rawValue': '54.2', 'unit': 'kg', 'referenceText': '55.4（上月）'}],
         summary='结合主诉与体重变化，提示存在吞咽功能下降风险，建议进行洼田饮水试验并记录每日进食量与呛咳次数。',
         abnormal=[{'name': '体重', 'rawValue': '54.2', 'unit': 'kg', 'referenceText': '55.4（上月）', 'note': '一个月内下降约 2%'}],
         review_decision='NEEDS_MORE_INPUT', review_comment='请补充洼田饮水试验结果与近三天进食记录，再行评估。'),
    dict(id=605, resident=105, title='骨密度检测报告', execution='SUCCEEDED', review='REJECTED',
         manual=None, metrics=[],
         summary='T 值提示骨质疏松，建议补充钙剂与维生素 D，并增加日照与负重活动。',
         abnormal=[{'name': '骨密度 T 值', 'rawValue': '-2.6', 'unit': 'SD', 'referenceText': '>-1.0', 'note': '低于参考范围'}],
         review_decision='REJECTED', review_comment='报告与本次筛查目的不符，请重新上传本院骨密度报告。',
         file=('骨密度检测报告-演示.txt', '合成演示文件：骨密度检测结果 T 值 -2.6，仅用于界面展示。\n')),
    dict(id=606, resident=110, title='营养风险筛查报告', execution='NEEDS_INPUT', review='NOT_READY',
         manual='近期食欲下降，进食量约为平时一半，家属反映老人消瘦明显。',
         metrics=[],
         needs_input=['上传的化验单照片模糊，无法读取白蛋白与总蛋白数值', '缺少近期体重记录']),
    dict(id=607, resident=107, title='血糖复查报告（补充资料后）', execution='DRAFT', review='NOT_READY',
         manual='按要求补充近三日空腹血糖与餐后血糖记录，附饮食清单。',
         metrics=[{'name': '空腹血糖', 'rawValue': '7.4', 'unit': 'mmol/L', 'referenceText': '3.9-6.1'},
                  {'name': '餐后 2 小时血糖', 'rawValue': '10.1', 'unit': 'mmol/L', 'referenceText': '<7.8'}],
         revision=2,
         history=dict(manual='近一周空腹血糖偏高，老人自述早餐后乏力。',
                      metrics=[{'name': '空腹血糖', 'rawValue': '8.1', 'unit': 'mmol/L', 'referenceText': '3.9-6.1'}],
                      summary='空腹血糖持续高于参考区间，建议完善餐后血糖与饮食记录后再次评估。',
                      review_decision='NEEDS_MORE_INPUT', review_comment='请补充近三日血糖记录与饮食清单。')),
    dict(id=608, resident=113, title='跌倒风险评估报告', execution='DRAFT', review='NOT_READY',
         manual='', metrics=[]),
]


def q(value):
    """SQL 字符串字面量：转义反斜杠与换行，便于整句按单行传输。"""
    if value is None:
        return 'NULL'
    text = (str(value)
            .replace('\\', '\\\\')
            .replace('\n', '\\n')
            .replace('\r', '')
            .replace("'", "''"))
    return "'" + text + "'"


def j(value):
    return q(json.dumps(value, ensure_ascii=False)) if value is not None else 'NULL'


def ts(dt):
    return q(dt.strftime('%Y-%m-%d %H:%M:%S.%f')[:-3])


def run_statements(out, batch=20):
    """逐批执行：每批合并成一条 -e 调用，避开一次性执行整份脚本。

    某批遇到重复键时 --force 继续执行同批剩余语句。
    main() 在写入前检查演示档案，避免无唯一键的明细被重复追加。
    """
    statements = [s for s in out if not s.startswith('__WRITE_FILE__')]
    for start in range(0, len(statements), batch):
        chunk = statements[start:start + batch]
        run_sql_e(' '.join(chunk), first=chunk[0])


def run_sql_e(script, first=''):
    proc = subprocess.run(
        ['docker', 'exec', 'zhiyiyunhu-verify-mysql-1', 'sh', '-c',
         f'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" --default-character-set=utf8mb4 '
         f'--force {DB} -e {shell_quote(script)}'],
        capture_output=True)
    stderr = proc.stderr.decode(errors='replace')
    if proc.returncode != 0:
        sys.stderr.write(stderr)
        sys.stderr.write('\n失败批次起始语句：' + first[:160] + '\n')
        raise SystemExit('SQL 执行失败')
    ignored = [line for line in stderr.splitlines() if 'ERROR 1062' in line]
    if ignored:
        sys.stderr.write(f'跳过 {len(ignored)} 条已在库中的记录\n')


def shell_quote(text):
    return "'" + text.replace("'", "'\\''") + "'"


def fetch_scalar(sql):
    proc = subprocess.run(
        ['docker', 'exec', '-i', MYSQL_CONTAINER, 'sh', '-c',
         f'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" --default-character-set=utf8mb4 -N {DB}'],
        input=sql.encode('utf-8'), capture_output=True)
    if proc.returncode != 0:
        raise SystemExit(proc.stderr.decode(errors='replace'))
    return proc.stdout.decode().strip()


def bed_id_of(room_id, index):
    return room_id * 10 + index


# ---------- 各业务段 ----------

def seed_facility(out):
    for building_id, name, code, floors in BUILDINGS:
        out.append(f'INSERT IGNORE INTO building(id,name,code,sort_order) VALUES '
                   f'({building_id},{q(name)},{q(code)},{building_id - 100});')
        for floor_id, floor_no, floor_name, rooms in floors:
            out.append(f'INSERT IGNORE INTO floor(id,building_id,name,floor_no) VALUES '
                       f'({floor_id},{building_id},{q(floor_name)},{floor_no});')
            for room_id, room_no, room_name, room_type, beds in rooms:
                out.append(f'INSERT IGNORE INTO room(id,floor_id,name,room_no,room_type) VALUES '
                           f'({room_id},{floor_id},{q(room_name)},{q(room_no)},{q(room_type)});')
                for index, bed_no in enumerate(beds, start=1):
                    status = 'DISABLED' if (room_id, bed_no) in DISABLED_BEDS else 'ENABLED'
                    out.append(f'INSERT IGNORE INTO bed(id,room_id,bed_no,status) VALUES '
                               f'({bed_id_of(room_id, index)},{room_id},{q(bed_no)},{q(status)});')


def seed_care_items(out, ids):
    """按编码 upsert：已有同编码项目复用 id，缺失时为新增项分配固定 id。

    编码是唯一键，直接指定主键会因既有验证数据而撞唯一键，
    所以先查已有 id，再为新增项顺延编号。
    """
    next_id = int(fetch_scalar('SELECT COALESCE(MAX(id), 0) + 1 FROM care_item;') or 1)
    for code, name, description in CARE_ITEMS:
        existing = fetch_scalar(f'SELECT id FROM care_item WHERE code={q(code)} LIMIT 1;')
        if existing:
            ids[code] = int(existing)
            continue
        out.append(f'INSERT INTO care_item(id,code,name,description) VALUES '
                   f'({next_id},{q(code)},{q(name)},{q(description)});')
        ids[code] = next_id
        next_id += 1


def seed_residents(out):
    for (rid, name, gender, birth, level, phone, contact, relation, health, allergy) in RESIDENTS:
        resident_no = f'ZY{TODAY.strftime("%Y%m%d")}{rid:04d}'
        status = 'LEFT' if rid == 114 else 'ACTIVE'
        out.append(
            'INSERT IGNORE INTO resident(id,resident_no,name,gender,birth_date,phone,'
            'contact_name,contact_phone,contact_relation,care_level,health_notes,allergy_notes,status) VALUES '
            f'({rid},{q(resident_no)},{q(name)},{q(gender)},{q(birth)},{q(phone)},'
            f'{q(contact)},{q(phone)},{q(relation)},{q(level)},{q(health)},{q(allergy)},{q(status)});')
        if rid == 114:
            continue
        if rid <= 108 or rid in (113, 115):
            out.append('INSERT IGNORE INTO resident_assignment(resident_id,caregiver_id,start_date,status,created_by) '
                       f'VALUES ({rid},3,{q((TODAY - timedelta(days=20)).isoformat())},"ACTIVE",2);')


def seed_admissions(out):
    beds = [
        (bed_id_of(10111, 1), 101), (bed_id_of(10111, 2), 102),
        (bed_id_of(10112, 1), 103), (bed_id_of(10112, 2), 104),
        (bed_id_of(10113, 1), 105), (bed_id_of(10113, 2), 106),
        (bed_id_of(10121, 1), 107), (bed_id_of(10121, 2), 108),
        # 康复楼一侧也住有老人，避免床位分布只集中在一栋
        (bed_id_of(10211, 1), 109), (bed_id_of(10211, 2), 110),
        (bed_id_of(10211, 3), 111), (bed_id_of(10212, 1), 112),
    ]
    admit_at = datetime.combine(TODAY - timedelta(days=45), datetime.min.time()).replace(hour=2)
    admission_id = 201
    for offset, (bed_id, rid) in enumerate(beds):
        admit = admit_at + timedelta(minutes=offset * 7)
        out.append('INSERT IGNORE INTO admission_record(id,resident_id,admit_at,status,note,operated_by) VALUES '
                   f'({admission_id},{rid},{ts(admit)},"ACTIVE",{q("演示数据：办理入住")},2);')
        out.append('INSERT IGNORE INTO active_residency(resident_id,bed_id,admission_id,since) VALUES '
                   f'({rid},{bed_id},{admission_id},{ts(admit)});')
        admission_id += 1

    transfer_at = datetime.combine(TODAY - timedelta(days=10), datetime.min.time()).replace(hour=3)
    out.append('INSERT IGNORE INTO bed_transfer_record(admission_id,from_bed_id,to_bed_id,transfer_at,reason,operated_by) '
               f'VALUES (202,{bed_id_of(10111, 2)},{bed_id_of(10123, 1)},{ts(transfer_at)},'
               f'{q("家属要求朝南房间")},2);')
    out.append(f'UPDATE active_residency SET bed_id={bed_id_of(10123, 1)},since={ts(transfer_at)} '
               'WHERE resident_id=102;')

    admit = datetime.combine(TODAY - timedelta(days=30), datetime.min.time()).replace(hour=5)
    discharge = datetime.combine(TODAY - timedelta(days=3), datetime.min.time()).replace(hour=6)
    out.append('INSERT IGNORE INTO admission_record(id,resident_id,admit_at,discharge_at,status,note,operated_by) VALUES '
               f'(213,114,{ts(admit)},{ts(discharge)},"DISCHARGED",{q("护理期结束，家属接回家中")},2);')


def dedup_key(resident_id, item_id, start):
    raw = (f'{resident_id}|{item_id}|{start.strftime("%Y-%m-%dT%H:%M")}|'
           f'{(start + timedelta(hours=1)).strftime("%Y-%m-%dT%H:%M")}')
    return hashlib.sha256(raw.encode()).hexdigest()


def seed_care(out, item_ids):
    start_day = TODAY - timedelta(days=13)
    plan_ids = {}
    plan_id = 301
    for (rid, _name, _g, _b, level, *_rest) in RESIDENTS:
        if rid > 108:
            break
        out.append('INSERT IGNORE INTO care_plan(id,resident_id,version_no,status,start_date,note,created_by) VALUES '
                   f'({plan_id},{rid},1,"ACTIVE",{q(start_day.isoformat())},'
                   f'{q("演示护理计划（" + level + " 护理）")},2);')
        plan_ids[rid] = plan_id
        for ordinal, (code, freq, slots) in enumerate(PLAN_ITEMS[level], start=1):
            plan_item = plan_id * 100 + ordinal
            out.append('INSERT IGNORE INTO care_plan_item(id,plan_id,care_item_id,frequency,time_slots,start_date,assignee_id) '
                       f'VALUES ({plan_item},{plan_id},{item_ids[code]},{q(freq)},{q(slots)},{q(start_day.isoformat())},3);')
        plan_id += 1

    task_id = 1001
    writes = []
    record_rows = []
    today_slots = []
    plan_item_ids = {}
    for (rid, _name, _g, _b, level, *_rest) in RESIDENTS:
        if rid not in plan_ids:
            continue
        item_index = 0
        for code, _freq, slots in PLAN_ITEMS[level]:
            item_index += 1
            item_id = item_ids[code]
            plan_item_ids[(rid, item_id)] = plan_ids[rid] * 100 + item_index
            for slot in slots.split(','):
                hh, mm = map(int, slot.split(':'))
                for day_offset in range(13, -1, -1):
                    day = TODAY - timedelta(days=day_offset)
                    window_start = datetime.combine(day, datetime.min.time()).replace(hour=hh, minute=mm)
                    window_end = window_start + timedelta(hours=1)
                    if day < TODAY:
                        status = 'COMPLETED'
                    elif window_start <= NOW:
                        today_slots.append((rid, item_id, window_start, task_id))
                        status = 'PENDING'
                    else:
                        status = 'PENDING'
                    writes.append((task_id, rid, item_id, window_start, window_end, status, day < TODAY))
                    task_id += 1

    completed = int(len(today_slots) * 0.7)
    today_status = {}
    for index, (_rid, _item, _ws, tid) in enumerate(today_slots):
        if index < completed:
            today_status[tid] = 'COMPLETED'
        elif index < completed + 3:
            today_status[tid] = 'IN_PROGRESS'
        elif index == completed + 3:
            today_status[tid] = 'CANCELLED'
        else:
            today_status[tid] = 'PENDING'

    for (tid, rid, item_id, ws, we, _status, past) in writes:
        status = today_status.get(tid, _status)
        out.append(
            'INSERT IGNORE INTO care_task(id,resident_id,care_item_id,plan_id,plan_item_id,'
            'window_start,window_end,assignee_id,status,dedup_key,created_by,created_at) '
            f'VALUES ({tid},{rid},{item_id},{plan_ids[rid]},{plan_item_ids[(rid, item_id)]},'
            f'{ts(ws)},{ts(we)},3,{q(status)},'
            f'{q(dedup_key(rid, item_id, ws))},2,{ts(ws - timedelta(days=1))});')
        if past or status == 'COMPLETED':
            abnormal = tid % 17 == 0
            record_rows.append(
                f'({tid},"START",3,NULL,NULL,{ts(ws + timedelta(minutes=3))}),'
                f'({tid},"COMPLETE",3,{q("ABNORMAL" if abnormal else "NORMAL")},'
                f'{q("血压偏高，已复测并上报" if abnormal else "已按规范完成，情况平稳")},'
                f'{ts(ws + timedelta(minutes=20))})')
        elif status == 'IN_PROGRESS':
            record_rows.append(f'({tid},"START",3,NULL,NULL,{ts(ws + timedelta(minutes=2))})')
        elif status == 'CANCELLED':
            record_rows.append(f'({tid},"CANCEL",2,NULL,{q("老人外出就诊，任务取消")},{ts(ws + timedelta(minutes=1))})')

    for start in range(0, len(record_rows), 150):
        out.append('INSERT INTO care_task_record(task_id,action,operator_id,result,note,occurred_at) VALUES '
                   + ','.join(record_rows[start:start + 150]) + ';')

    out.append('INSERT INTO care_task_record(task_id,action,operator_id,result,note,occurred_at) VALUES '
               f'(1001,"CORRECTION",2,"NORMAL",{q("复测血压 138/84，上一记录数值有误，已更正")},{ts(NOW)});')


def seed_knowledge(out):
    doc_id = 401
    version_id = 501
    for title, category, description, text in KNOWLEDGE:
        out.append('INSERT IGNORE INTO knowledge_document(id,title,description,category,status,created_by) VALUES '
                   f'({doc_id},{q(title)},{q(description)},{q(category)},"DRAFT",2);')
        out.append('INSERT IGNORE INTO knowledge_version(id,document_id,version_no,source_text,ingest_status,'
                   'publish_status,chunk_count,embedding_model,embedding_profile,created_by,ready_at,published_at) VALUES '
                   f'({version_id},{doc_id},1,{q(text)},"READY","PUBLISHED",'
                   f'{max(3, len(text) // 220)},{q("text-embedding-v4")},{q("text-embedding-v4:1024")},2,'
                   f'{ts(NOW - timedelta(days=7))},{ts(NOW - timedelta(days=7))});')
        out.append(f'UPDATE knowledge_document SET status="PUBLISHED",active_version_id={version_id} '
                   f'WHERE id={doc_id};')
        doc_id += 1
        version_id += 1


def seed_reports(out):
    for spec in REPORTS:
        rid = spec['id']
        revision = spec.get('revision', 1)
        has_history = 'history' in spec
        # 当前输入是否已提交：补充资料后的新版本仍是草稿
        submitted = spec['execution'] != 'DRAFT'
        # attempt 不随新版本重置，与 ReportService.newRevision 一致
        attempt = 1 if submitted or has_history else 0
        result_version = 1 if (spec.get('summary') or spec.get('needs_input')) else 0

        out.append(
            'INSERT IGNORE INTO ai_report(id,resident_id,title,current_revision,execution_status,review_status,'
            'current_attempt,current_result_version,current_result_ref,summary,submitted_by,submitted_at,'
            'created_by,created_at) VALUES '
            f'({rid},{spec["resident"]},{q(spec["title"])},{revision},{q(spec["execution"])},{q(spec["review"])},'
            f'{attempt},{result_version},'
            f'{q("result:" + str(attempt) + ":" + str(result_version)) if submitted else "NULL"},'
            f'{q(spec.get("summary"))},{2 if submitted else "NULL"},'
            f'{ts(NOW - timedelta(days=6)) if submitted else "NULL"},2,{ts(NOW - timedelta(days=8))});')

        input_id = rid * 10 + revision
        out.append(
            'INSERT IGNORE INTO ai_report_input(id,report_id,revision,manual_text,metrics_json,status,'
            'submitted_at,created_by) VALUES '
            f'({input_id},{rid},{revision},{q(spec.get("manual"))},{j(spec.get("metrics") or [])},'
            f'{q("SUBMITTED" if submitted else "DRAFT")},'
            f'{ts(NOW - timedelta(days=6)) if submitted else "NULL"},2);')

        if has_history:
            hist = spec['history']
            out.append(
                'INSERT IGNORE INTO ai_report_input(id,report_id,revision,manual_text,metrics_json,status,'
                'submitted_at,created_by) VALUES '
                f'({rid * 10 + 1},{rid},1,{q(hist["manual"])},{j(hist["metrics"])},"SUBMITTED",'
                f'{ts(NOW - timedelta(days=9))},2);')
            out.append(
                'INSERT IGNORE INTO ai_report_result(report_id,attempt,result_version,summary,abnormal_items,'
                'needs_input,result_digest,created_at) VALUES '
                f'({rid},1,1,{q(hist["summary"])},"[]","[]",{q("demo-" + str(rid))},'
                f'{ts(NOW - timedelta(days=9))});')
            out.append(
                'INSERT IGNORE INTO ai_report_review(report_id,input_revision,attempt,result_version,decision,'
                'comment,reviewer_id,created_at) VALUES '
                f'({rid},1,1,1,{q(hist["review_decision"])},{q(hist["review_comment"])},2,'
                f'{ts(NOW - timedelta(days=8))});')

        if spec.get('summary'):
            out.append(
                'INSERT IGNORE INTO ai_report_result(report_id,attempt,result_version,summary,abnormal_items,'
                'needs_input,result_digest,created_at) VALUES '
                f'({rid},{attempt},{result_version},{q(spec["summary"])},'
                f'{j(spec.get("abnormal") or [])},"[]",{q("demo-" + str(rid))},'
                f'{ts(NOW - timedelta(days=6))});')
        elif spec.get('needs_input'):
            out.append(
                'INSERT IGNORE INTO ai_report_result(report_id,attempt,result_version,summary,abnormal_items,'
                'needs_input,result_digest,created_at) VALUES '
                f'({rid},{attempt},{result_version},NULL,"[]",{j(spec["needs_input"])},'
                f'{q("demo-" + str(rid))},{ts(NOW - timedelta(days=6))});')

        if spec.get('review_decision'):
            out.append(
                'INSERT IGNORE INTO ai_report_review(report_id,input_revision,attempt,result_version,decision,'
                'comment,reviewer_id,created_at) VALUES '
                f'({rid},{revision},{attempt},{result_version},{q(spec["review_decision"])},'
                f'{q(spec.get("review_comment"))},2,{ts(NOW - timedelta(days=5))});')

        if submitted:
            out.append(
                'INSERT IGNORE INTO integration_submission(submission_type,business_id,idempotency_key,'
                'input_revision,attempt,status,attempt_count,job_id,created_at) VALUES '
                f'("REPORT_ANALYSIS",{rid},{q("report:" + str(rid) + ":r" + str(revision) + ":a1")},'
                f'{revision},1,"DELIVERED",1,{q("demo-job-" + str(rid))},{ts(NOW - timedelta(days=6))});')

        if spec.get('file'):
            name, content = spec['file']
            sha = hashlib.sha256(content.encode()).hexdigest()
            storage_key = f'{TODAY.year:04d}/{TODAY.month:02d}/{TODAY.day:02d}/demo-{rid}.txt'
            out.append(
                'INSERT IGNORE INTO file_object(id,storage_key,original_name,content_type,size_bytes,sha256,'
                'purpose,owner_user_id,business_type,business_id,status,attached_at) VALUES '
                f'({rid * 10 + 9},{q(storage_key)},{q(name)},"text/plain",{len(content.encode())},{q(sha)},'
                f'"REPORT_INPUT",2,"REPORT",{rid},"ATTACHED",{ts(NOW - timedelta(days=8))});')
            out.append(f'INSERT IGNORE INTO ai_report_input_file(input_id,file_id,sort_order) '
                       f'VALUES ({input_id},{rid * 10 + 9},0);')
            out.append(f'__WRITE_FILE__ {storage_key} {rid}')


def seed_chat(out):
    out.append('INSERT IGNORE INTO chat_conversation(owner_id,title,status,message_count,updated_at) VALUES '
               f'(2,{q("近一周跌倒风险较高的老人有哪些")},"ACTIVE",4,{ts(NOW - timedelta(days=1))}),'
               f'(2,{q("压疮护理频次要求是什么")},"ACTIVE",6,{ts(NOW - timedelta(days=2))});')


CHECK_SQL = '''
SELECT 'residents', COUNT(*) FROM resident WHERE id BETWEEN 101 AND 116
UNION ALL SELECT 'beds', COUNT(*) FROM bed
UNION ALL SELECT 'active_residency', COUNT(*) FROM active_residency
UNION ALL SELECT 'care_tasks', COUNT(*) FROM care_task
UNION ALL SELECT 'care_task_records', COUNT(*) FROM care_task_record
UNION ALL SELECT 'reports', COUNT(*) FROM ai_report WHERE id BETWEEN 601 AND 608
UNION ALL SELECT 'knowledge_docs', COUNT(*) FROM knowledge_document
UNION ALL SELECT 'chat_conversations', COUNT(*) FROM chat_conversation;
'''

FILE_CONTENTS = {
    605: '合成演示文件：骨密度检测结果 T 值 -2.6，仅用于界面展示。\n',
}


def run_sql_one(statement, ignore_missing=False):
    proc = subprocess.run(
        ['docker', 'exec', 'zhiyiyunhu-verify-mysql-1', 'sh', '-c',
         f'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" --default-character-set=utf8mb4 '
         f'{DB} -e {shell_quote(statement)}'],
        capture_output=True)
    if proc.returncode != 0:
        err = proc.stderr.decode(errors='replace')
        if ignore_missing and 'ERROR 1062' in err:
            return  # 已存在
        sys.stderr.write(err + '\n' + statement[:160] + '\n')
        raise SystemExit('SQL 执行失败')


def write_file_into_container(storage_key, rid):
    target_dir = '/app/data/files/' + storage_key.rsplit('/', 1)[0]
    proc = subprocess.run(
        ['docker', 'exec', '-i', BUSINESS_CONTAINER, 'sh', '-c',
         f'mkdir -p {target_dir} && cat > /app/data/files/{storage_key}'],
        input=FILE_CONTENTS[rid].encode(), capture_output=True)
    if proc.returncode != 0:
        sys.stderr.write(proc.stderr.decode(errors='replace'))


def build_sql():
    out = []
    item_ids = {}
    seed_facility(out)
    seed_care_items(out, item_ids)
    seed_residents(out)
    seed_admissions(out)
    seed_care(out, item_ids)
    seed_knowledge(out)
    seed_reports(out)
    seed_chat(out)
    files = [line.split()[1:] for line in out if line.startswith('__WRITE_FILE__')]
    statements = [s for s in out if not s.startswith('__WRITE_FILE__')]
    return statements, files


CLEAN_SQL = [
    'DELETE FROM care_task_record WHERE task_id BETWEEN 1001 AND 1999',
    'DELETE FROM care_task WHERE id BETWEEN 1001 AND 1999',
    'DELETE FROM care_plan_item WHERE plan_id BETWEEN 301 AND 399',
    'DELETE FROM care_plan WHERE id BETWEEN 301 AND 399',
    'DELETE FROM bed_transfer_record WHERE admission_id BETWEEN 201 AND 299',
    'DELETE FROM active_residency WHERE resident_id BETWEEN 101 AND 116',
    'DELETE FROM admission_record WHERE id BETWEEN 201 AND 299',
    'DELETE FROM resident_assignment WHERE resident_id BETWEEN 101 AND 116',
    'DELETE FROM ai_report_input_file WHERE input_id BETWEEN 6010 AND 6089',
    'DELETE FROM ai_report_review WHERE report_id BETWEEN 601 AND 608',
    'DELETE FROM ai_report_result WHERE report_id BETWEEN 601 AND 608',
    'DELETE FROM ai_report_input WHERE report_id BETWEEN 601 AND 608',
    'DELETE FROM integration_submission WHERE business_id BETWEEN 601 AND 608',
    'DELETE FROM ai_report WHERE id BETWEEN 601 AND 608',
    'DELETE FROM file_object WHERE id BETWEEN 6001 AND 6999',
    'DELETE FROM knowledge_version WHERE id BETWEEN 501 AND 599',
    'DELETE FROM knowledge_document WHERE id BETWEEN 401 AND 499',
    'DELETE FROM resident WHERE id BETWEEN 101 AND 116',
    'DELETE FROM bed WHERE id BETWEEN 101111 AND 102299',
    'DELETE FROM room WHERE id BETWEEN 10111 AND 102299',
    'DELETE FROM floor WHERE id BETWEEN 1011 AND 1099',
    'DELETE FROM building WHERE id BETWEEN 101 AND 199',
    'DELETE FROM care_item WHERE id BETWEEN 201 AND 299',
    'DELETE FROM chat_conversation WHERE id >= 4',
]


def main():
    parser = argparse.ArgumentParser(description='直接向本地验证库写入合成演示数据')
    parser.add_argument('--check', action='store_true', help='只统计行数')
    parser.add_argument('--reset', action='store_true', help='先删除旧的演示数据再写入')
    parser.add_argument('--emit-sql', metavar='PATH', help='只把 SQL 写到文件，不执行')
    args = parser.parse_args()

    if args.emit_sql:
        statements, _files = build_sql()
        with open(args.emit_sql, 'w', encoding='utf-8') as fh:
            fh.write('START TRANSACTION;\n' + '\n'.join(statements) + '\nCOMMIT;\n')
        print(f'SQL 已写入 {args.emit_sql}')
        return

    if args.check:
        print(fetch_scalar(CHECK_SQL))
        return

    if args.reset:
        for statement in CLEAN_SQL:
            run_sql_one(statement, ignore_missing=True)
        print('已清理旧的演示数据。')
    elif int(fetch_scalar('SELECT COUNT(*) FROM resident WHERE id BETWEEN 101 AND 116;')):
        print('已有演示档案，跳过写入，避免重复追加分配、任务记录与审核记录。')
        return

    statements, files = build_sql()
    run_statements(statements)
    for key, rid in files:
        write_file_into_container(key, int(rid))

    print('演示数据写入完成：')
    print(fetch_scalar(CHECK_SQL))


if __name__ == '__main__':
    main()
