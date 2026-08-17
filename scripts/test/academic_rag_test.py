"""
Academic Researcher Agent Test Suite - Phase 3.3
Usage:
  python academic_rag_test.py --step build     # Build test knowledge base
  python academic_rag_test.py --step rag       # Test RAG recall
  python academic_rag_test.py --step tune      # Tune chunking parameters
  python academic_rag_test.py --step bench     # Benchmark concurrent retrieval
  python academic_rag_test.py --step all       # Run all tests
"""

import json
import time
import uuid
import statistics
import argparse
import os
from concurrent.futures import ThreadPoolExecutor, as_completed
from typing import List, Dict

import requests
import psycopg2

# ==================== Config ====================

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))

RDS_CONFIG = {
    "host": "pgm-2ze35dr08wjkom718o.rwlb.rds.aliyuncs.com",
    "port": 5432,
    "dbname": "vector_rag",
    "user": "academic_user",
    "password": "Ry123+++",
}

DASHSCOPE_API_KEY = "sk-5aa9afb445594f5a86c5a7d797264ce3"
DASHSCOPE_EMBEDDING_URL = "https://dashscope.aliyuncs.com/api/v1/services/embeddings/text-embedding/text-embedding"
EMBEDDING_MODEL = "text-embedding-v2"

# ==================== DashScope Embedding ====================

def get_embeddings_batch(texts: List[str], model: str = EMBEDDING_MODEL) -> List[List[float]]:
    headers = {
        "Authorization": f"Bearer {DASHSCOPE_API_KEY}",
        "Content-Type": "application/json"
    }
    payload = {
        "model": model,
        "input": {"texts": texts},
        "parameters": {"text_type": "document"}
    }
    resp = requests.post(DASHSCOPE_EMBEDDING_URL, headers=headers, json=payload, timeout=60)
    resp.raise_for_status()
    data = resp.json()
    if "output" not in data or "embeddings" not in data["output"]:
        raise ValueError(f"DashScope API error: {data}")
    return [item["embedding"] for item in data["output"]["embeddings"]]


def get_embedding_single(text: str) -> List[float]:
    return get_embeddings_batch([text])[0]


# ==================== Knowledge Base Build ====================

def ingest_papers_to_pgvector(papers: List[dict], chunk_size: int = 512, overlap: int = 100):
    """Ingest papers into PGVector academic_vectors table with configurable chunking"""
    conn = psycopg2.connect(**RDS_CONFIG)
    conn.autocommit = True
    cur = conn.cursor()
    total_chunks = 0

    for paper in papers:
        paper_id = paper["paperId"]
        title = paper["title"]
        authors = paper["authors"]
        year = paper["year"]
        source = paper["source"]
        evidence_level = paper["evidenceLevel"]

        # Delete existing data for this paper (idempotent)
        cur.execute("DELETE FROM academic_vectors WHERE metadata->>'paperId' = %s", (paper_id,))

        # Ingest abstract
        abstract_text = paper["abstract"]
        abstract_metadata = json.dumps({
            "paperId": paper_id, "chunkIndex": 0, "title": title,
            "authors": authors, "year": year, "source": source,
            "evidenceLevel": evidence_level, "section": "Abstract",
            "totalChunks": 1, "chunkSize": chunk_size, "overlap": overlap
        })

        try:
            abstract_embedding = get_embedding_single(abstract_text)
        except Exception as e:
            print(f"  WARNING: Failed to embed abstract for {paper_id}: {e}")
            continue

        cur.execute(
            "INSERT INTO academic_vectors (id, content, metadata, embedding) VALUES (%s, %s, %s, %s)",
            (str(uuid.uuid4()), abstract_text, abstract_metadata, abstract_embedding)
        )
        total_chunks += 1
        print(f"  [abstract] {paper_id} - {title[:50]}...")

        # Ingest sections with chunking
        chunk_index = 1
        for section in paper.get("sections", []):
            section_heading = section["heading"]
            section_content = section["content"]

            # Chunk by character count (1 token ~ 4 chars)
            chars_per_chunk = chunk_size * 4
            overlap_chars = overlap * 4

            chunks = []
            start = 0
            while start < len(section_content):
                end = start + chars_per_chunk
                chunk_text = section_content[start:end]
                if chunk_text.strip():
                    chunks.append(chunk_text)
                start += chars_per_chunk - overlap_chars

            if not chunks:
                chunks = [section_content]

            # Batch embed
            try:
                chunk_embeddings = get_embeddings_batch(chunks)
            except Exception as e:
                print(f"  WARNING: Failed to embed {paper_id} section {section_heading}: {e}")
                chunk_index += len(chunks)
                continue

            for i, (chunk_text, chunk_embedding) in enumerate(zip(chunks, chunk_embeddings)):
                chunk_metadata = json.dumps({
                    "paperId": paper_id, "chunkIndex": chunk_index, "title": title,
                    "authors": authors, "year": year, "source": source,
                    "evidenceLevel": evidence_level, "section": section_heading,
                    "totalChunks": len(chunks) + 1, "chunkSize": chunk_size, "overlap": overlap
                })
                cur.execute(
                    "INSERT INTO academic_vectors (id, content, metadata, embedding) VALUES (%s, %s, %s, %s)",
                    (str(uuid.uuid4()), chunk_text, chunk_metadata, chunk_embedding)
                )
                chunk_index += 1
                total_chunks += 1

            print(f"  [section] {section_heading} ({len(chunks)} chunks)")

        print(f"  Paper {paper_id} total: {chunk_index} chunks")

    cur.close()
    conn.close()
    print(f"\nTotal chunks ingested: {total_chunks}")
    return total_chunks


# ==================== RAG Recall Test ====================

RAG_TEST_QUERIES = [
    {"query": "What is the Transformer architecture?", "expected_paper_ids": ["arXiv:1706.03762"], "category": "exact"},
    {"query": "How does BERT pre-training work?", "expected_paper_ids": ["arXiv:1810.04805"], "category": "exact"},
    {"query": "What is retrieval-augmented generation?", "expected_paper_ids": ["arXiv:2012.14947"], "category": "exact"},
    {"query": "How does Mamba achieve linear-time complexity?", "expected_paper_ids": ["arXiv:2401.15884"], "category": "exact"},
    {"query": "How to improve machine translation with neural networks?", "expected_paper_ids": ["arXiv:1409.0473", "arXiv:1706.03762"], "category": "semantic"},
    {"query": "What are the methods for aligning language models with human preferences?", "expected_paper_ids": ["arXiv:2203.02155"], "category": "semantic"},
    {"query": "Efficient inference techniques for large language models", "expected_paper_ids": ["arXiv:2104.08691"], "category": "semantic"},
    {"query": "How to combine LLMs with classical planning systems?", "expected_paper_ids": ["arXiv:2305.14314"], "category": "semantic"},
    {"query": "attention mechanism in deep learning", "expected_paper_ids": ["arXiv:1706.03762", "arXiv:1409.0473"], "category": "cross"},
    {"query": "dense retrieval for question answering", "expected_paper_ids": ["arXiv:1908.10084", "arXiv:2012.14947"], "category": "cross"},
    {"query": "few-shot learning with large language models", "expected_paper_ids": ["arXiv:2005.14165"], "category": "cross"},
    {"query": "state space models for sequence modeling", "expected_paper_ids": ["arXiv:2401.15884"], "category": "cross"},
]


def test_rag_recall(top_k: int = 5, similarity_threshold: float = 0.5) -> Dict:
    """Test RAG recall quality with configurable parameters"""
    print(f"\n{'='*60}")
    print(f"RAG Recall Test (topK={top_k}, threshold={similarity_threshold})")
    print(f"{'='*60}")

    results = []
    conn = psycopg2.connect(**RDS_CONFIG)
    cur = conn.cursor()

    for test_case in RAG_TEST_QUERIES:
        query = test_case["query"]
        expected_ids = test_case["expected_paper_ids"]
        category = test_case["category"]

        query_embedding = get_embedding_single(query)
        emb_str = str(query_embedding)

        cur.execute("""
            SELECT content, metadata,
                   1 - (embedding <=> %s::vector) AS cosine_similarity
            FROM academic_vectors
            WHERE 1 - (embedding <=> %s::vector) > %s
            ORDER BY embedding <=> %s::vector
            LIMIT %s
        """, (emb_str, emb_str, similarity_threshold, emb_str, top_k))

        rows = cur.fetchall()
        retrieved_paper_ids = set()
        for row in rows:
            metadata = row[1] if isinstance(row[1], dict) else json.loads(row[1])
            retrieved_paper_ids.add(metadata.get("paperId", "unknown"))

        hit_count = len(retrieved_paper_ids & set(expected_ids))
        recall = hit_count / len(expected_ids) if expected_ids else 0
        precision = hit_count / len(retrieved_paper_ids) if retrieved_paper_ids else 0

        result = {
            "query": query, "category": category, "expected": expected_ids,
            "retrieved": list(retrieved_paper_ids), "hit_count": hit_count,
            "recall": recall, "precision": precision, "total_results": len(rows)
        }
        results.append(result)

        status = "OK" if recall >= 1.0 else "PARTIAL" if recall > 0 else "MISS"
        print(f"  [{status}] [{category}] Q: {query[:50]}...")
        print(f"    Expected: {expected_ids}, Retrieved: {list(retrieved_paper_ids)}")
        print(f"    Recall={recall:.0%}, Precision={precision:.0%}")

    cur.close()
    conn.close()

    avg_recall = statistics.mean([r["recall"] for r in results])
    avg_precision = statistics.mean([r["precision"] for r in results])

    category_stats = {}
    for cat in ["exact", "semantic", "cross"]:
        cat_results = [r for r in results if r["category"] == cat]
        if cat_results:
            category_stats[cat] = {
                "avg_recall": statistics.mean([r["recall"] for r in cat_results]),
                "avg_precision": statistics.mean([r["precision"] for r in cat_results]),
            }

    summary = {"avg_recall": avg_recall, "avg_precision": avg_precision,
               "category_stats": category_stats, "results": results}

    print(f"\n{'='*60}")
    print(f"RAG Recall Summary: Avg Recall={avg_recall:.1%}, Avg Precision={avg_precision:.1%}")
    for cat, stats in category_stats.items():
        print(f"  [{cat}] Recall={stats['avg_recall']:.1%}, Precision={stats['avg_precision']:.1%}")
    print(f"{'='*60}")

    return summary


# ==================== Chunking Tuning ====================

def tune_chunking_parameters():
    """Test different chunking parameters and compare recall"""
    print(f"\n{'='*60}")
    print("Chunking Parameter Tuning")
    print(f"{'='*60}")

    papers = json.load(open(os.path.join(SCRIPT_DIR, "test_papers.json"), encoding="utf-8"))

    param_configs = [
        {"chunk_size": 256, "overlap": 50, "label": "256/50 (10% overlap)"},
        {"chunk_size": 512, "overlap": 100, "label": "512/100 (20% overlap)"},
        {"chunk_size": 512, "overlap": 150, "label": "512/150 (30% overlap)"},
        {"chunk_size": 1024, "overlap": 200, "label": "1024/200 (20% overlap)"},
    ]

    results = []
    for config in param_configs:
        print(f"\n--- Testing: {config['label']} ---")
        ingest_papers_to_pgvector(papers, chunk_size=config["chunk_size"], overlap=config["overlap"])
        recall_result = test_rag_recall(top_k=5, similarity_threshold=0.5)
        results.append({
            "config": config,
            "avg_recall": recall_result["avg_recall"],
            "avg_precision": recall_result["avg_precision"],
        })

    print(f"\n{'='*60}")
    print("Chunking Parameter Comparison")
    print(f"{'Config':<30} {'Recall':<10} {'Precision':<10}")
    print("-" * 50)
    for r in results:
        print(f"{r['config']['label']:<30} {r['avg_recall']:<10.1%} {r['avg_precision']:<10.1%}")

    best = max(results, key=lambda x: x["avg_recall"])
    print(f"\nRecommended: {best['config']['label']} (Recall={best['avg_recall']:.1%})")
    return results


# ==================== Concurrent Benchmark ====================

def benchmark_concurrent_retrieval(concurrency_levels=None, queries_per_level=10):
    """Benchmark PGVector concurrent retrieval performance"""
    if concurrency_levels is None:
        concurrency_levels = [1, 2, 5, 10]

    print(f"\n{'='*60}")
    print("PGVector Concurrent Retrieval Benchmark")
    print(f"{'='*60}")

    test_queries = [
        "transformer self-attention mechanism",
        "BERT pre-training method",
        "retrieval augmented generation",
        "language model alignment with human feedback",
        "dense passage retrieval for question answering",
        "efficient transformer inference",
        "planning with large language models",
        "Mamba state space model",
        "GPT-3 few-shot learning",
        "neural machine translation attention"
    ]

    print("Preparing query embeddings...")
    query_embeddings = []
    for q in test_queries:
        emb = get_embedding_single(q)
        query_embeddings.append(str(emb))

    results = []

    for concurrency in concurrency_levels:
        print(f"\n--- Concurrency: {concurrency} ---")
        latencies = []
        errors = 0

        def run_query(emb_str):
            start = time.time()
            try:
                conn = psycopg2.connect(**RDS_CONFIG)
                cur = conn.cursor()
                cur.execute("""
                    SELECT id, 1 - (embedding <=> %s::vector) AS similarity
                    FROM academic_vectors
                    ORDER BY embedding <=> %s::vector
                    LIMIT 5
                """, (emb_str, emb_str))
                cur.fetchall()
                cur.close()
                conn.close()
                return (time.time() - start) * 1000
            except Exception:
                return -1

        with ThreadPoolExecutor(max_workers=concurrency) as executor:
            futures = []
            for i in range(queries_per_level):
                emb = query_embeddings[i % len(query_embeddings)]
                futures.append(executor.submit(run_query, emb))

            for future in as_completed(futures):
                latency = future.result()
                if latency > 0:
                    latencies.append(latency)
                else:
                    errors += 1

        if latencies:
            sorted_lat = sorted(latencies)
            stats = {
                "concurrency": concurrency,
                "successful_queries": len(latencies),
                "errors": errors,
                "avg_latency_ms": statistics.mean(latencies),
                "p50_latency_ms": statistics.median(latencies),
                "p95_latency_ms": sorted_lat[int(len(sorted_lat) * 0.95)] if len(sorted_lat) > 1 else sorted_lat[0],
                "min_latency_ms": min(latencies),
                "max_latency_ms": max(latencies),
                "qps": len(latencies) / (sum(latencies) / 1000)
            }
            results.append(stats)
            print(f"  Avg: {stats['avg_latency_ms']:.1f}ms, P50: {stats['p50_latency_ms']:.1f}ms, "
                  f"P95: {stats['p95_latency_ms']:.1f}ms, QPS: {stats['qps']:.1f}")

    print(f"\n{'='*60}")
    print("Concurrent Retrieval Summary")
    print(f"{'Conc':<6} {'Avg(ms)':<10} {'P50(ms)':<10} {'P95(ms)':<10} {'QPS':<8}")
    print("-" * 44)
    for r in results:
        print(f"{r['concurrency']:<6} {r['avg_latency_ms']:<10.1f} {r['p50_latency_ms']:<10.1f} "
              f"{r['p95_latency_ms']:<10.1f} {r['qps']:<8.1f}")

    return results


# ==================== Main ====================

def main():
    parser = argparse.ArgumentParser(description="Academic Researcher Agent Test Suite")
    parser.add_argument("--step", choices=["build", "rag", "tune", "bench", "all"],
                        default="all", help="Which step to run")
    parser.add_argument("--chunk-size", type=int, default=512)
    parser.add_argument("--overlap", type=int, default=100)
    parser.add_argument("--top-k", type=int, default=5)
    parser.add_argument("--threshold", type=float, default=0.5)
    args = parser.parse_args()

    papers = json.load(open(os.path.join(SCRIPT_DIR, "test_papers.json"), encoding="utf-8"))

    if args.step == "build":
        print("Building test knowledge base...")
        ingest_papers_to_pgvector(papers, chunk_size=args.chunk_size, overlap=args.overlap)

    elif args.step == "rag":
        test_rag_recall(top_k=args.top_k, similarity_threshold=args.threshold)

    elif args.step == "tune":
        tune_chunking_parameters()

    elif args.step == "bench":
        benchmark_concurrent_retrieval()

    elif args.step == "all":
        print("=" * 60)
        print("Phase 3.3 Complete Test Suite")
        print("=" * 60)

        print("\n[Step 1/3] Building test knowledge base...")
        ingest_papers_to_pgvector(papers, chunk_size=args.chunk_size, overlap=args.overlap)

        print("\n[Step 2/3] Testing RAG recall...")
        test_rag_recall(top_k=args.top_k, similarity_threshold=args.threshold)

        print("\n[Step 3/3] Benchmarking concurrent retrieval...")
        benchmark_concurrent_retrieval(concurrency_levels=[1, 5, 10], queries_per_level=10)

        print("\n" + "=" * 60)
        print("All tests completed!")
        print("=" * 60)


if __name__ == "__main__":
    main()
