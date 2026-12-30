# The network engine

`firestack.aar` is [Firestack](https://github.com/celzero/firestack) (commit `390ee9e6a7`, the one of Rethink v059), built
with [build.sh](build.sh) after applying [firestack.patch](firestack.patch). The patch takes things out and fixes four bugs:

- all code for Rethink's paid servers (registration, tokens, server lists) is gone;
- the lookup of how popular a name is, at Rethink's server, is gone;
- the public address is looked up only at Mullvad (`am.i.mullvad.net`), and only when you tap for it;
- a DNS query that found no usable proxy now reports that, and not another error;
- an answered name lookup is let go of after a quarter of a second. It was held for two minutes, and when Android gave its
  port to another app in that time, the lookup of that app counted as one of the first app, and took the first app's VPN;
- a ping through a WireGuard VPN is sent as a ping. It was sent as UDP to port 0, so no ping through a VPN was ever answered;
- a VPN that is given another one to run through connects anew at once. If it had started less than five seconds before, it
  kept its direct connection. With `hop=required` in its configuration, it does not connect at all until it has the other one.

Firestack is under the [Mozilla Public License 2.0](https://www.mozilla.org/MPL/2.0/), and so are the changes in the patch.
This folder is the source code offer that the MPL asks for.

The file of 30 December 2026 was built on Windows with the same source, Go version and options as in build.sh, but with
NDK 28.2.13676358. Its classes and functions are the same as those of the file before it.

For the [leak test](../leaktest/README.md), the engine is needed for a PC processor: run the build with
`-target=android/amd64`.
