"""进程级依赖容器。

在 lifespan 中构建一次，路由与图通过 FastAPI Depends 取用。
图中的节点只接收这些端口对象，不读取环境变量、不直接建连接。
"""

from __future__ import annotations

from dataclasses import dataclass

from zhiyi_ai.core.settings import Settings
from zhiyi_ai.infrastructure.chroma.store import VectorStore
from zhiyi_ai.infrastructure.http.java_client import JavaClient
from zhiyi_ai.infrastructure.llm.chat_client import ChatClient
from zhiyi_ai.infrastructure.llm.embedding_client import EmbeddingClient
from zhiyi_ai.infrastructure.mongo.client import MongoStore


@dataclass
class Container:
    settings: Settings
    mongo: MongoStore
    vectors: VectorStore
    chat: ChatClient
    embeddings: EmbeddingClient
    java: JavaClient


_container: Container | None = None


def build_container(settings: Settings) -> Container:
    global _container
    _container = Container(
        settings=settings,
        mongo=MongoStore(settings),
        vectors=VectorStore(settings),
        chat=ChatClient(settings),
        embeddings=EmbeddingClient(settings),
        java=JavaClient(settings),
    )
    return _container


def get_container() -> Container:
    if _container is None:
        raise RuntimeError("依赖容器尚未初始化")
    return _container


async def close_container() -> None:
    global _container
    if _container is not None:
        await _container.mongo.close()
        _container = None
