# 工程目录总览

以下目录均已实际创建，运行代码文件仅在各 README 中列为实施计划。

```text
zhiyiyunhu/
├── README.md / AGENTS.md / .gitignore
├── apps/admin-web/
│   ├── src/
│   │   ├── app/ router/ layouts/ stores/
│   │   ├── features/
│   │   │   ├── auth/ dashboard/ residents/ assessments/
│   │   │   ├── beds/ admissions/ care-plans/ care-tasks/
│   │   │   └── reports/ ai-workbench/ knowledge/ system/ audit/
│   │   ├── shared/{api,stream,components,composables,utils}/
│   │   └── styles/ assets/
│   └── tests/{unit,component}/
├── services/business-api/
│   ├── src/main/java/com/hexiao/zhiyiyunhu/
│   │   ├── modules/
│   │   │   ├── identity/ resident/ assessment/ facility/ admission/
│   │   │   ├── careplan/ caretask/ dashboard/ file/
│   │   │   └── aireport/ aichat/ knowledge/ audit/ integration/
│   │   ├── platform/{web,security,redis,ai,storage,observability,config}/
│   │   └── shared/
│   ├── src/main/resources/mapper/
│   └── src/test/java/com/hexiao/zhiyiyunhu/{unit,integration,security,contract}/
├── services/ai-service/
│   ├── src/zhiyi_ai/
│   │   ├── api/{routes,dependencies}/ schemas/ application/
│   │   ├── graphs/{chat,report,knowledge}/
│   │   ├── retrieval/ parsers/ prompts/ tools/ ports/
│   │   ├── jobs/ callbacks/ core/ observability/
│   │   └── infrastructure/{mongo,chroma,llm,ocr,http,tempfiles}/
│   └── tests/{unit,integration,contract,fixtures}/
├── contracts/{common,public,internal,events,schemas,examples}/
├── database/
│   ├── mysql/{migrations,seeds,fixtures}/
│   ├── mongodb/indexes/
│   ├── chroma/collections/
│   └── redis/
├── deploy/{compose,nginx,env,observability,backup}/
├── tests/{contract,e2e,ai-evaluation,performance,fixtures}/
├── tools/{dev,scaffold,ops}/
├── .github/workflows/
└── docs/{architecture,handoff,quality,operations}/
```

Java 每个业务模块进一步按 api、controller、dto、application、domain、infrastructure 划分；跨模块只调用公开应用能力。前端每个 feature 进一步按 pages、components、api 划分，报告和 AI 工作台另有 composables。这些子目录不是待办文字，均已落盘。

[完整文件索引](04-file-inventory.md)列出当前文件；单个 README 内的“计划文件”是 Claude 后续需要创建的实现文件。
