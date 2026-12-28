# Deivox leagues and Battle Radio

## Decisions for the beta

Deivox membership stays at $3.99 per month. Every active member gets the expanded Barvis allowance, including someone who earned or received membership. Nobody has to buy another tier, compete, join a league or sponsor a battle. Free users can enter either league, vote, pitch music and earn editorial placement.

### What the public rules and product pages suggest

| Source | Useful practice | Deivox decision |
| --- | --- | --- |
| [Rap Fame weekly paid contest](https://rapfame.app/tournaments/rules/tier1/weekly-en) | Twenty popular entries and five staff wild cards make the shortlist. A primary artist cannot take consecutive wild cards. This is a contest format, separate from head-to-head battles. | Let staff spotlight discoveries outside the standings. Consider a cooldown for repeat features. Keep vote totals out of league points. |
| [RapApp](https://rap-app.com/en) | Hosts can run cups or leagues with generated brackets, byes and standings. | Use a weekly draw and no penalty for an unmatched signup. Keep a future finals invitation separate from each weekly commitment. |
| [RapBattle](https://rapbattle.co) | Monday beat drop, Friday reveal and Sunday live championship give spectators predictable times to return. | Use Monday UTC draws with a five-day submission window and at least the weekend to vote. Publish a recap after settlement. |
| [LetsBeef](https://www.letsbeef.com/forums/faq.php?faq=lbfaq_tournaments) and [rules](https://letsbeef.com/rules.php) | Multiple formats and a credit for voting, with rules against multi-account voting. | Keep the two formats separate, enforce listening to both sides, and prioritize battles under three ballots in free rotation. Evaluate judge rewards only after abuse testing. |

These are published mechanics. They do not establish audience size, fairness in practice or competitor profitability.

## Weekly competition

Under Battles, choose Leagues. Choose Acapella, On Beat or both, then one, two or three rounds for the next Monday only. Changing the selection replaces that week's choice. Pause removes the pending check-in. Existing matches remain in place. There is no automatic re-entry.

The server pairs matching formats and round counts, skipping blocked pairs and banned users. The draw is randomized and greedy. An odd field, incompatible preferences, blocks or no eligible beat may leave someone unmatched. No loss is recorded. On Beat uses the same library beat for both sides. The pilot validates beat tags and declared duration, not the actual presence of music in the file.

Each verse has a 90-second limit. Five days are divided evenly into round deadlines. Once both entries arrive the existing battle player opens that round to voting and the next round can begin. Each round alternates which artist appears first. The app does not publish a matchup card for an incomplete round. Existing uploads are live battle-only tracks, so this does not guarantee secrecy from someone with a direct track link.

Voting ends the following Monday. Each round needs three ballots. More round wins earns three match points, a tie earns one each and a defeat earns zero. Incomplete matches and matches without quorum earn nothing. Equal points share rank. The season follows the month of the Monday draw. The previous month remains visible for results that settle across a month boundary. Ordinary battles can earn existing crowns and chart appearances but never league points.

## Battle Radio economics

Each push adds one unit to the battle's weight for the remaining voting window. Either participant can buy more. In this pilot, a placement covers both verses of one active battle card. A multi-round league matchup has a card for each completed pair. The current pilot uses 10 existing credits per unit. No dollar checkout or conversion is implied.

Every five minutes the server chooses one sponsored card using proportional weights and up to three distinct free cards. All active battles remain eligible for organic discovery. A team pick can also appear once. If an artist is blocked, that pair is hidden. A draw offers placement, not guaranteed listens, unique impressions or ballots. A newly submitted purchase can change the current selection. A tiny audience can make even a large share worth little.

| Hypothetical $5 units | Pushes | Only two buyers | Eight additional battles at one push each |
| --- | ---: | ---: | ---: |
| $100 on battle A | 20 | 90.91% | 66.67% |
| $10 on battle B | 2 | 9.09% | 6.67% |
| Other battles combined | 0 or 8 | 0% | 26.67% |

With ten buyers, the total is $150 gross for 30 units. Over 120 sponsored selections with that exact pool, the targets are 80 for A, 8 for B and 4 for each other battle. Money does not change ballot weight. Exposure can change the voting audience and the likelihood of meeting quorum. Track that effect before introducing material prizes. For a prize-bearing championship, use independently assigned judges and keep radio voting as an audience award.

## Discovery and capacity

Artists can send one replaceable song to the playlist team through the track menu. Reviewers open the inbox in Battle Radio and use the existing official playlist editor. A weekly editorial pick can come from a casual or league battle. Beat of the Day and attached beats link back to the beat library.

The review service defaults to 40 daily starts. BARVIS_DAILY_LIMIT accepts whole numbers from 1 through 2880. This upper bound reflects the two-per-minute scheduler, not a throughput guarantee. [Workers AI pricing](https://developers.cloudflare.com/workers-ai/platform/pricing/) includes 10,000 free neurons per day and charges $0.011 per 1,000 extra on Workers Paid. [Workers pricing](https://developers.cloudflare.com/workers/platform/pricing/) lists a $5 monthly minimum. One $3.99 sale cannot cover a new $5 subscription. If Deivox already pays that minimum, 100,000 incremental billable neurons cost $1.10. Measure actual model usage, retries, backlog and net receipts before raising the cap. The app's 40 reviews are not a provider quota.

## Launch checks

- Migration 0028_arena.sql follows the existing 0026_ai_days.sql and 0027_track_collab.sql on the integration branch. Apply it before deploying the worker. Never apply the superseded separate Plus pilot migration from earlier branch history.
- In staging, test two Android accounts and a web listener through a complete round, including app restart, end-of-audio advancement, blocking, late submissions and cross-device vote eligibility. Confirm the playlist editor and credit ledger with test accounts.
- Before selling pushes for cash, add impression receipts, refund rules for removed battles, spend limits and an explicit store-compliant price. Existing credit spending is implemented. No cash product is configured.
- Track check-ins, match rate by round count, no-shows, median time to three independent ballots, sponsor share versus actual exposure, return rate and playlist discovery for first-time artists.
- Next candidates are a monthly opt-in finals bracket, merit wild cards, neutral reserve judges, missed-round recovery and review of repeat opponent pairings. These are outside the current pilot.
