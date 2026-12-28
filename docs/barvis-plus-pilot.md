# Barvis Plus pilot

Plus is private review access that works with or without a standard membership. It has no public badge, voting power, league placement or effect on the existing subscription. The $9.99 monthly price is a proposal. This pilot has no purchase or renewal flow.

| Access | Short feedback | Full lyric reviews included |
| --- | --- | --- |
| Free | First song | None |
| Standard | 5 per rolling 24 hours | 1 per rolling 7 days |
| Plus, with or without Standard | 10 per rolling 24 hours | 3 per rolling 7 days |

Usage counts across plan changes. A member who already used one included full review gets two more upon activating Plus. After Plus expires the underlying plan resumes automatically. Full reviews still need eligible English lyrics. Automatic feedback respects account and song preferences.

## Test environment

1. Apply worker migration 0026 after 0025 in the test database. Use a worker with an AI binding. No accounts are enrolled by migration.
2. With a freshly authenticated administrator session, POST `{"handle":"artist","days":7}` to `/v1/admin/barvis-plus`. This replaces the pilot end date relative to now. Use zero days to revoke. Admin actions are logged.
3. Reopen Membership as that artist and check the Plus end date. Open an eligible song, request an included review and check the remaining count on another song. Check the credit balance before and after.
4. Revoke the grant and refresh Membership. Verify standard benefits and expiry are unchanged. Old clients understand the free flag but may describe weekly limits inaccurately.

## Capacity before checkout

The shared worker currently starts about 40 reviews per UTC day across all plans. Four fully active Plus artists could fill that with short reviews alone. Start with one or two invited accounts. Track queue age, failed requests and actual provider spend alongside usage. Compare a week before and during the pilot. This query shows workload across the whole service, without exposing lyrics or handles.

```sql
SELECT kind, state, COUNT(*) AS requests, SUM(tries) AS attempts,
       ROUND(AVG((done_at - created_at) / 60000.0), 1) AS avg_minutes,
       MAX(CASE WHEN state = 'waiting' THEN
         (unixepoch() * 1000 - created_at) / 60000 END) AS oldest_wait_minutes
FROM barvis_notes
WHERE created_at >= (unixepoch() - 604800) * 1000 OR state IN ('waiting', 'busy')
GROUP BY kind, state;
```

Before selling access, measure unit costs, ensure short reviews still get served under load, and implement verified billing, cancellation, restoration and refunds. Keep the pilot grant separate from paid access. Future battle analysis should use a separate allowance and have no path to write official results.
