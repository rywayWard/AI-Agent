CREATE INDEX IF NOT EXISTS idx_academic_vectors_lexical
    ON public.academic_vectors USING gin
    (to_tsvector('simple', coalesce(metadata->>'title', '') || ' ' ||
        coalesce(metadata->>'sourceName', '') || ' ' || content));

CREATE INDEX IF NOT EXISTS idx_academic_vectors_session
    ON public.academic_vectors ((metadata->>'sessionId'));
