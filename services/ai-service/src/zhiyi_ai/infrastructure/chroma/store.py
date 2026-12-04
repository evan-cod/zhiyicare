"""Chroma 向量库适配。

以 documentVersion 作为元数据过滤条件：只有已发布版本会被检索，
下线或未发布的版本即使已入库也不会出现在结果中。
"""

from __future__ import annotations

from dataclasses import dataclass

import chromadb
from chromadb.config import Settings as ChromaSettings

from zhiyi_ai.core.settings import Settings

@dataclass
class RetrievedChunk:
    chunk_id: str
    text: str
    document_id: int
    document_title: str
    document_version: int
    section: str
    score: float


class VectorStore:
    def __init__(self, settings: Settings) -> None:
        self._client = chromadb.PersistentClient(
            path=settings.chroma_path,
            settings=ChromaSettings(anonymized_telemetry=False, allow_reset=True),
        )
        # Chroma 固定集合的向量维度，沿用原有 1024 维集合。
        collection_name = settings.chroma_collection
        if settings.embedding_dimensions != 1024:
            collection_name = f"{collection_name}_d{settings.embedding_dimensions}"
        self._collection = self._client.get_or_create_collection(
            name=collection_name,
            metadata={"hnsw:space": "cosine"},
        )

    def replace(self, chunks: list[dict], vectors: list[list[float]]) -> None:
        if not chunks:
            return
        self._collection.upsert(
            ids=[c["chunkId"] for c in chunks],
            documents=[c["text"] for c in chunks],
            embeddings=vectors,
            metadatas=[{
                "documentId": c["documentId"],
                "documentTitle": c["documentTitle"],
                "documentVersion": c["documentVersion"],
                "section": c["section"],
                "chunkIndex": c["chunkIndex"],
            } for c in chunks],
        )

        document_id = chunks[0]["documentId"]
        version = chunks[0]["documentVersion"]
        stored = self._collection.get(where={"$and": [
            {"documentId": document_id}, {"documentVersion": version}
        ]}, include=[])["ids"]
        expected = {chunk["chunkId"] for chunk in chunks}
        obsolete = [item for item in stored if item not in expected]
        if obsolete:
            self._collection.delete(ids=obsolete)
        if not expected.issubset(stored):
            raise RuntimeError("写入后无法读取全部文档片段")

    def reconcile(self, keep: set[tuple[int, int]]) -> dict[tuple[int, int], int]:
        result = self._collection.get(include=["metadatas"])
        counts: dict[tuple[int, int], int] = {}
        obsolete = []
        for entry_id, metadata in zip(result["ids"], result["metadatas"], strict=True):
            metadata = metadata or {}
            key = (metadata.get("documentId"), metadata.get("documentVersion"))
            if key in keep:
                counts[key] = counts.get(key, 0) + 1
            else:
                obsolete.append(entry_id)
        for start in range(0, len(obsolete), 1000):
            self._collection.delete(ids=obsolete[start:start + 1000])
        return counts

    def query(self, vector: list[float], published_versions: dict[int, int], top_k: int) -> list[RetrievedChunk]:
        """published_versions: documentId -> 当前已发布版本。

        Chroma 不支持"元数据等于字典中任一值"的原生表达，因此按每个文档版本分别查询后合并排序。
        文档数量有限，逐版本查询的成本可控且语义明确。
        """
        results: list[RetrievedChunk] = []
        if not published_versions:
            return results
        for document_id, version in published_versions.items():
            response = self._collection.query(
                query_embeddings=[vector],
                n_results=top_k,
                where={"$and": [{"documentId": document_id}, {"documentVersion": version}]},
            )
            docs = response.get("documents") or [[]]
            metas = response.get("metadatas") or [[]]
            dists = response.get("distances") or [[]]
            ids = response.get("ids") or [[]]
            for i, text in enumerate(docs[0]):
                meta = metas[0][i] or {}
                distance = dists[0][i] if dists and dists[0] else 1.0
                results.append(RetrievedChunk(
                    chunk_id=ids[0][i],
                    text=text,
                    document_id=int(meta.get("documentId", 0)),
                    document_title=str(meta.get("documentTitle", "")),
                    document_version=int(meta.get("documentVersion", 0)),
                    section=str(meta.get("section", "")),
                    score=max(0.0, 1.0 - float(distance)),
                ))
        results.sort(key=lambda r: r.score, reverse=True)
        return results[:top_k]

    def healthy(self) -> bool:
        try:
            self._client.heartbeat()
            return True
        except Exception:
            return False
