# Contributing

Bug reports, Wiki data corrections and pull requests are all welcome. For bigger changes, please open an
[issue](https://github.com/aknaus1/field-guide/issues) first so we can agree on the approach before you write
the code.

## Running the plugin from source

You'll need JDK 11 (the [Plugin Hub](https://github.com/runelite/plugin-hub#setting-up-the-development-environment)
recommends Eclipse Temurin 11).

1. Open this folder as a Gradle project in IntelliJ IDEA, or any other IDE with Gradle support.
2. Run the `run` Gradle task (`./gradlew run`, or `gradlew.bat run` on Windows). This starts a RuneLite
   client in developer mode with the plugin loaded. You can also run the `main` method of
   `src/test/java/com/fieldguide/FieldGuidePluginTest.java` with the VM option `-ea`.
3. If you log in with a Jagex account, follow RuneLite's
   [Using Jagex Accounts](https://github.com/runelite/runelite/wiki/Using-Jagex-Accounts) guide.

To try routing, install [Shortest Path](https://runelite.net/plugin-hub/show/shortest-path) from the Plugin Hub
in that client.

## Before you open a pull request

The [Build workflow](.github/workflows/build.yml) runs the first two checks below on every pull request. It
also runs `python .github/scripts/check_plugin_manifest.py` (the Plugin Hub's checks on
`runelite-plugin.properties` and `icon.png`) and compiles `src/main` with the Plugin Hub's own standard
build file. It runs weekly against the newest RuneLite release too, because the Plugin Hub rebuilds every
plugin whenever RuneLite updates.

- `./gradlew build` compiles the plugin and runs the Java tests.
- `python -m unittest discover -s tools -p "test_*.py"` runs the data tools' offline tests (Python 3).
- For panel changes, `./gradlew cleanTest test --tests '*PanelShots*' -Dfg.shots=true` renders sample pages
  to `build/fg-shots/` without a game client, and notes any text that's cut short in `layout.txt`. Check
  the result in the client too: hover and focus colours only show there.
- If you change `LICENSE` or `THIRD_PARTY_NOTICES.md`, copy the file to `src/main/resources/META-INF/` as
  well. The Plugin Hub only ships the JAR, so those copies are what users actually get, and
  `DistributionNoticesTest` fails if they don't match.
- Add a line to [CHANGELOG.md](CHANGELOG.md).
- Please don't add dependencies. The plugin uses the Plugin Hub's `build=standard`, which replaces
  `build.gradle` and only provides the RuneLite client, Lombok and JetBrains annotations. Anything else
  needs a `build=gradle` submission with hash verification and a slower review.
- The plugin makes no network requests, and should stay that way: data is bundled, prices come from
  RuneLite, and routing goes through the Shortest Path plugin's messages.
- The Plugin Hub's automatic review only covers plugins under 200k tokens of `src/main` code, so keep new
  code lean.
- Keep the Gradle wrapper on 8.x. The Plugin Hub builds with Gradle 8.10, and Gradle 9 needs JDK 17 to run,
  while the hub and this guide use JDK 11. To update it, run
  `./gradlew wrapper --gradle-version <8.x> --distribution-type bin --gradle-distribution-sha256-sum <checksum>`
  with the checksum from [Gradle's release checksums](https://gradle.org/release-checksums/).

## Bundled data

`src/main/resources/com/fieldguide/field-guide-data.json.gz` is generated from the OSRS Wiki's Bucket tables
and page wikitext by `tools/wiki_data.py`. Every download is cached in `tools/cache/`, so a second run sends no
requests, and each run rewrites `tools/coverage-report.md`, which lists row counts, join rates and every row
the generator dropped or changed.

```
python -I tools/wiki_data.py                                  # from the cache; downloads only what's missing
python -I tools/wiki_data.py --refresh                        # download everything again
python -I tools/wiki_data.py --refresh-table infobox_monster  # download one table again
```

Downloads need `FIELD_GUIDE_WIKI_CONTACT` set to your email address or repository URL; the scripts put it in
the User-Agent, as the [MediaWiki API etiquette](https://www.mediawiki.org/wiki/API:Etiquette) asks.
`tools/wiki_api.py` sends requests one at a time with `maxlag`, follows the server's retry instructions, and
stops the run on an API error rather than overwriting a cache file. NPCs whose Wiki pages give no game id also
get their infobox picture, fetched as a small thumbnail (`npc-images` in the cache); those pictures are Jagex's,
not CC BY-NC-SA (see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)).

Two inputs are curated by hand rather than downloaded: `tools/shop-rules.json` (what each shop needs) and
`tools/item-uses.json` (the notes that lead an item's **Uses**, keyed by Wiki item page). A note is a few
`[lead, text]` lines in your own words, not copied from the Wiki, with the `wiki` page you checked it against.
Write what stands out about the item at a glance, not what its page's sections already list: a `Made from` line
is hidden when Made by has rows, and a `Get it` line when Made by, Shops, Gathering or Dropped by has any. The generator stops if a note's page no longer exists or a line is too long (lead 16, text 140 characters).

The snapshot is written to `tools/out/`. After regenerating:

1. Read the new `tools/coverage-report.md` for anything that looks wrong.
2. Copy the snapshot over the one in `src/main/resources/com/fieldguide/`.
3. Update the record counts `GuideDataTest` pins, and the retrieval dates and NPC picture count in
   [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) and its `META-INF` copy.

## Releasing

1. Set the same version in `runelite-plugin.properties` (`version=`, which the Plugin Hub shows) and in
   `build.gradle` (the Build workflow fails if they differ), and add the release date to `CHANGELOG.md`.
2. Push, then update `commit=` in this plugin's file in your fork of
   [runelite/plugin-hub](https://github.com/runelite/plugin-hub#updating-a-plugin) and open a pull request.

## Licence

By contributing, you agree that your contributions are licensed under the repository's
[BSD 2-Clause licence](LICENSE).
