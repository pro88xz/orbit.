# Only originals

The phone looks first (`WatermarkCheck`): names, credits inside the file, and marks on the picture. Then, for anything Orbit's camera didn't take, a few small pictures go to `check-originals`, which asks Google where else they are on the web. Only the very same picture on a stock site counts.

It is off until somebody turns it on. While it is off, nothing is sent.

## Turning it on

1. In Google Cloud, open the project that sends Orbit's alerts. Turn on billing and the Cloud Vision API. There is no new key: the server uses the account it already has for alerts.
2. In Supabase, open the SQL editor and run one of these:

```sql
update server_settings set value = 'watch' where name = 'originals_mode';     -- write down what would be refused, refuse nothing
update server_settings set value = 'block' where name = 'originals_mode';     -- refuse stock
update server_settings set value = 'off' where name = 'originals_mode';       -- send nothing
update server_settings set value = '1000' where name = 'originals_monthly';   -- pictures a month, all of them together
```

Start with `watch`. See how often it is right before it may refuse anybody:

```sql
select state, site, near, count(*) from original_checks group by 1, 2, 3 order by 4 desc;   -- 'waiting' that stays means Google doesn't answer
select * from original_spend;
```

A maker who presses "This is mine" is in the reviewers' list under "not original". Apps from before this don't send pictures, so their posts are not compared.
