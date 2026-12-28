-- Earlier releases used SELF_RESOLVED for both idle and manually confirmed sessions.
-- Preserve the distinction between unverified history and explicit demo fixtures.
UPDATE ai_conversation SET troubleshoot_outcome = 'UNVERIFIED'
WHERE troubleshoot_outcome = 'SELF_RESOLVED' AND conversation_id NOT LIKE 'demo-conv-%';
