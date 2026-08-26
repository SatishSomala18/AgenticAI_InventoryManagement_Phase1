"""Ingestion script: loads inventory_manual.md into ChromaDB — POC-07 Phase 2."""
from __future__ import annotations

import argparse
import hashlib
import logging
from pathlib import Path
from typing import Optional

import chromadb
from langchain_text_splitters import RecursiveCharacterTextSplitter

ROOT_DIR = Path(__file__).parent.parent
MANUAL_PATH = ROOT_DIR / "rag" / "inventory_manual.md"
CHROMA_DIR = ROOT_DIR / "chroma_db"
COLLECTION_NAME = "inventory_manual"
CHUNK_SIZE = 600
CHUNK_OVERLAP = 50
_EMBEDDING_DIM = 64  # Lightweight dimension for offline use

LOGGER = logging.getLogger(__name__)


def _hash_embed(text: str) -> list[float]:
    """Deterministic hash-based embedding — no network or model download required."""
    digest = hashlib.sha256(text.encode("utf-8")).digest()
    values: list[float] = []
    for byte in digest:
        values.append((byte / 128.0) - 1.0)
    # Pad or truncate to _EMBEDDING_DIM
    while len(values) < _EMBEDDING_DIM:
        values.append(0.0)
    return values[:_EMBEDDING_DIM]


def _load_chunks(manual_path: Optional[Path] = None) -> list:
    """Load and split the inventory manual into chunks."""
    path = manual_path or MANUAL_PATH
    from langchain_community.document_loaders import TextLoader  # noqa: PLC0415

    loader = TextLoader(str(path), encoding="utf-8")
    raw_docs = loader.load()
    splitter = RecursiveCharacterTextSplitter(
        chunk_size=CHUNK_SIZE, chunk_overlap=CHUNK_OVERLAP
    )
    return splitter.split_documents(raw_docs)


def ingest_inventory_manual(
    reset: bool = False,
    manual_path: Optional[Path] = None,
    chroma_dir: Optional[Path] = None,
) -> int:
    """Ingest the inventory manual into ChromaDB.

    Args:
        reset: When True, delete and recreate the collection before ingestion.
        manual_path: Override path to the markdown manual.
        chroma_dir: Override path to the ChromaDB directory.

    Returns:
        Number of chunks ingested.
    """
    effective_chroma_dir = chroma_dir or CHROMA_DIR
    effective_chroma_dir.mkdir(parents=True, exist_ok=True)

    client = chromadb.PersistentClient(path=str(effective_chroma_dir))

    if reset:
        try:
            client.delete_collection(COLLECTION_NAME)
            LOGGER.info("Deleted existing collection '%s'.", COLLECTION_NAME)
        except Exception:
            pass  # Collection may not exist yet

    existing = {c.name for c in client.list_collections()}
    if COLLECTION_NAME in existing and not reset:
        count = client.get_collection(COLLECTION_NAME).count()
        if count >= 20:
            LOGGER.info("Collection '%s' already has %d chunks; skipping ingest.", COLLECTION_NAME, count)
            return count

    chunks = _load_chunks(manual_path)
    LOGGER.info("Ingesting %d chunks into '%s'.", len(chunks), COLLECTION_NAME)

    collection = client.get_or_create_collection(
        COLLECTION_NAME,
        metadata={"hnsw:space": "cosine"},
    )

    ids = [f"chunk_{i}" for i in range(len(chunks))]
    documents = [c.page_content for c in chunks]
    metadatas = [c.metadata or {} for c in chunks]
    embeddings = [_hash_embed(doc) for doc in documents]

    collection.upsert(ids=ids, documents=documents, metadatas=metadatas, embeddings=embeddings)
    LOGGER.info("Ingestion complete. %d chunks stored.", len(chunks))
    return len(chunks)


def main() -> None:
    """CLI entry point for running ingestion."""
    logging.basicConfig(level=logging.INFO)
    parser = argparse.ArgumentParser(description="Ingest inventory manual into ChromaDB")
    parser.add_argument("--reset", action="store_true", help="Delete and recreate collection")
    args = parser.parse_args()
    count = ingest_inventory_manual(reset=args.reset)
    print(f"Ingested {count} chunks into collection '{COLLECTION_NAME}'.")


if __name__ == "__main__":
    main()
