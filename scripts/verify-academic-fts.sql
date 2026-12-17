BEGIN;
INSERT INTO public.academic_vectors (content, metadata) VALUES
    ('An overview of efficient attention.', '{"title":"Linformer","sessionId":"session-a"}'),
    ('Another Linformer result.', '{"sessionId":"session-b"}'),
    ('A shared Linformer abstract.', '{"source":"arxiv"}');

DO $verify$
DECLARE
    session_hits int;
    shared_hits int;
BEGIN
    SELECT count(*) FILTER (WHERE metadata->>'sessionId' = 'session-a'),
           count(*) FILTER (WHERE metadata->>'sessionId' IS NULL)
    INTO session_hits, shared_hits
    FROM public.academic_vectors
    WHERE to_tsvector('simple', coalesce(metadata->>'title', '') || ' ' ||
        coalesce(metadata->>'sourceName', '') || ' ' || content)
        @@ websearch_to_tsquery('simple', 'Linformer');
    IF session_hits <> 1 OR shared_hits <> 1 THEN
        RAISE EXCEPTION 'Unexpected lexical results: session=%, shared=%', session_hits, shared_hits;
    END IF;
END;
$verify$;
ROLLBACK;
