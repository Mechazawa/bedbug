# Security policy

## Reporting a vulnerability

Report a security problem privately through GitHub: open the
[Security tab](https://github.com/Mechazawa/bedbug/security) of this repository and choose
**Report a vulnerability**. Do not open a public issue for it.

Say what is affected (the Bedbug version, the Minecraft version, client or server), how to reproduce
it, and what an attacker could do with it. An add-on, a world or a server that shows the problem
helps most.

You get an answer within a week. A confirmed problem is fixed in a new release, and the report is
published as a GitHub security advisory once that release is out.

## Supported versions

Only the newest release gets security fixes. Update to it before you report.

## Scope

In scope: Bedbug itself, the jars on its GitHub releases, Modrinth and CurseForge pages, and the
add-ons it carries. Examples: an add-on or a server that makes Bedbug run code or read or write
files outside what Bedrock allows, a crash a server can cause on every client that joins, or a
downloaded file that is used without its checksum being checked.

Out of scope: problems in Minecraft, Fabric, Iris or other mods, and in third-party add-ons that do
not depend on a defect in Bedbug.

## Verifying a download

Each release states how to check that a jar was built by this repository's release workflow. See
"Verifying a download" in the README.
