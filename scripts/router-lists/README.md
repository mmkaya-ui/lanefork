# Optimized blocklists for a router

Three of HaGeZi's lists, cut down to the entries that block something people really look up. About a
tenth of the size, and nearly the same effect. Made for AdGuard Home on a GL.iNet Flint 2; works with
anything that reads AdGuard lists. How much each list catches is measured every week: see [STATS.md](STATS.md).

## Use it

In AdGuard Home: **Filters → DNS blocklists → Add blocklist → Add a custom list**, with this address
(put your own account and repository name in):

    https://raw.githubusercontent.com/OWNER/REPO/main/lists/all-in-one.txt

Then turn off the three big lists. If you want to be able to switch them one by one, add
`pro-plus.txt`, `nsfw.txt` and `gambling-mini.txt` from the same folder instead.

The router fetches changes by itself: **Settings → General settings → Filters update interval**.

## How it stays up to date

Every Monday a [GitHub Action](.github/workflows/update.yml) downloads the full lists, compares them
with what people look up (Cisco Umbrella top 1 million) and visit (Chrome's top 1 million websites),
keeps the entries that match, and commits the result. If a source is down or suddenly almost empty, the
old lists stay. To run it at once: **Actions → Update lists → Run workflow**. To optimize another
list, add a line to `SOURCES` in [build.py](build.py).

## What it does not do

An entry is left out if no popular name matches it. Rarely visited sites on the full lists are therefore not
blocked. If a child must not reach *any* adult site, keep the full NSFW list, or use a
family DNS server such as Cloudflare's `1.1.1.3` upstream as well.

## Credits and licence

The entries come from [HaGeZi's DNS blocklists](https://github.com/hagezi/dns-blocklists) (GPL-3.0), changed
only by leaving entries out, so everything here is [GPL-3.0](LICENSE) too. Rankings:
[Cisco Umbrella popularity list](https://s3-us-west-1.amazonaws.com/umbrella-static/index.html) and
[Chrome UX Report](https://developer.chrome.com/docs/crux), through [crux-top-lists](https://github.com/zakird/crux-top-lists).
