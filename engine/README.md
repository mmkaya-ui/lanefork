# The network engine

`firestack.aar` is [Firestack](https://github.com/celzero/firestack) (commit `390ee9e6a7`, the one of Rethink v059), built
with [build.sh](build.sh) after applying [firestack.patch](firestack.patch). The patch only takes things out and fixes one bug:

- all code for Rethink's paid servers (registration, tokens, server lists) is gone;
- the lookup of how popular a name is, at Rethink's server, is gone;
- the public address is looked up only at Mullvad (`am.i.mullvad.net`), and only when you tap for it;
- a DNS query that found no usable proxy now reports that, and not another error.

Firestack is under the [Mozilla Public License 2.0](https://www.mozilla.org/MPL/2.0/), and so are the changes in the patch.
This folder is the source code offer that the MPL asks for.
