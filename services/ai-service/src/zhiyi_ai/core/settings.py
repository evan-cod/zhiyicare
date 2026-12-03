"""运行配置。

密钥只从环境变量读取，不写入仓库。模型与嵌入地址、名称、维度都可配置，
切换供应商不需要改代码。
"""

from __future__ import annotations

from functools import lru_cache

from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_prefix="ZYAI_", env_file=".env", extra="ignore")

    # 服务
    host: str = "0.0.0.0"
    port: int = 8001
    log_level: str = "INFO"

    # 供应商（OpenAI 兼容）
    llm_base_url: str = "https://dashscope.aliyuncs.com/compatible-mode/v1"
    llm_api_key: str = ""
    llm_model: str = "qwen4-max"
    llm_timeout_seconds: float = 90.0
    llm_max_retries: int = 2

    embedding_base_url: str = "https://dashscope.aliyuncs.com/compatible-mode/v1"
    embedding_api_key: str = ""
    embedding_model: str = "text-embedding-v4"
    embedding_dimensions: int = 1024
    embedding_batch_size: int = 8

    # 存储
    mongo_uri: str = "mongodb://127.0.0.1:27017"
    mongo_db: str = "zhiyiyunhu"
    chroma_path: str = "./data/chroma"
    chroma_collection: str = "care_sop"

    # 调用 Java
    java_base_url: str = "http://127.0.0.1:8080"
    java_service_token: str = "local-dev-service-token"
    java_timeout_seconds: float = 20.0

    # 编排
    retrieval_top_k: int = 5
    retrieval_min_score: float = 0.25
    max_graph_steps: int = 8
    max_tool_calls: int = 3
    conversation_history_turns: int = 6
    answer_max_tokens: int = 1200

    # 作业
    report_concurrency: int = 2
    job_lease_seconds: int = 90
    job_scan_interval_seconds: int = 30


@lru_cache
def get_settings() -> Settings:
    return Settings()
