# Adding a search engine

FrostWire Desktop and FrostWire for Android share their search engines, which live in this
directory. This guide is for adding or repairing one that reads a website or a web API.
[ARCHITECTURE_POSTMORTEM.md](ARCHITECTURE_POSTMORTEM.md) tells why the code looks like this.

## The parts

- `SearchPattern`: what is different in each engine. It makes the address to ask, and turns the
  answer into results. This is usually the only class you write.
- `CompositeFileSearchResult`: one result. Its builder takes a name, a size, a page and a source,
  and what can be done with it: `torrent(...)`, `download(...)` or `streaming(...)`.
- `CrawlingStrategy`: only for sites whose results need a second request each, for example to read
  the list of files. `One337xCrawlingStrategy` is one. It reads the page of one result and returns
  what it finds; `SearchPerformer` goes through the results and stops when the search does.
- `SearchPerformer`: runs one search. It asks once, for the first page only, on a background thread.
  You don't write or extend it.
- `SearchEngines`: the list of engines that both apps show.

`SearchPattern` asks with GET. For a form or a JSON API, override `getHttpMethod()` and
`getRequestBody(...)`, as `KnabenSearchPattern` does.

## An example

It reads a page with rows like
`<a href="/files/7">Manual.pdf</a> <span>1.5 MB</span>`. `ExampleSearchPattern` in the desktop tests
is the same code, and a test compares the two.

```java
public class ExampleSearchPattern implements SearchPattern {
  private static final String SITE = "https://example.com";
  private static final int MAX_RESULTS = 100;

  // The page is untrusted: every repetition has a limit, and none is inside another.
  private static final Pattern ROW =
      Pattern.compile(
          "<a href=\"(/files/[0-9]{1,18})\">([^<]{1,300})</a>\\s{0,20}"
              + "<span>([0-9.]{1,10}) ([KMGT]?B)</span>");

  @Override
  public String getSearchUrl(String encodedKeywords) {
    return SITE + "/search?q=" + encodedKeywords;
  }

  @Override
  public List<FileSearchResult> parseResults(String responseBody) {
    List<FileSearchResult> results = new ArrayList<>();
    if (responseBody == null) {
      return results;
    }
    Matcher row = ROW.matcher(responseBody);
    while (results.size() < MAX_RESULTS && row.find()) {
      String name = HtmlManipulator.replaceHtmlEntities(row.group(2)).trim();
      String page = SITE + row.group(1);
      results.add(
          CompositeFileSearchResult.builder()
              .displayName(name)
              .filename(name)
              .size(SizeParser.parseSize(row.group(3) + " " + row.group(4)))
              .detailsUrl(page)
              .source("Example")
              .download(page + "/download")
              .build());
    }
    return results;
  }
}
```

- The keywords arrive encoded for a URL.
- What a site sends is untrusted. Return an empty list for a page you don't understand, instead of
  throwing. Limit the results, and the repetitions in a regular expression: `.*` inside a group that
  repeats can keep the processor busy for minutes.
- Leave the size out, or use -1, when the site doesn't tell it.
- The source is the name you give the engine in `SearchEngines`.

## Showing it in the apps

1. Add an ID at the end of `SearchEngineID`, so the others keep their places.
2. Add a `web(...)` line to the list in `SearchEngines`. The order there is the order in the apps.
   Add the ID in `SearchEnginesTest` too.
3. Desktop:
   - a setting in `SearchEnginesSettings`, and its line in `DesktopSearchEngineAdapter`;
   - the setting in `SettingsAdapter`, in two places, for AI agents;
   - its package in `JdkWarmUp`, so the first search doesn't wait for it to load.
4. Android:
   - a key in `android/src/main/java/com/frostwire/android/core/Constants.java`, and its default in
     `android/src/main/java/com/frostwire/android/core/ConfigurationRepository.kt`;
   - its line in `android/src/main/java/com/frostwire/android/gui/AndroidSearchEngineAdapter.java`;
   - a switch in `android/res/xml/settings_search_engines.xml`, with its title in
     `android/res/values/strings.xml` and in every translation. If a translation reads the same as
     the English title, add the title to the list in
     `android/src/test/java/com/frostwire/android/core/AndroidStringResourceParityTest.java`.

An engine without its setting fails with "No setting for" or "No preference for" its ID.

## Testing it

- Save a real answer of the site, cut to a few results, in `common/src/test/resources`, and test
  `parseResults(...)` with it. Test a page without results too. `LinuxTrackerSearchPatternTest` is a
  good one to copy.
- Add a fuzz test next to the others in `common/fuzz/src/test/java/com/frostwire/search`: it looks
  for pages that make the parser throw or hang. Give it 2 to 5 saved answers to start from, in
  `common/fuzz/src/test/resources`.
- A test that asks the real site goes in `TorrentSiteSearchLiveTest` or a class like it, with
  `@Tag("live")`. It runs only with `./gradlew test -Plive`, because a site that is down must not
  fail our builds.
- From the main directory of the repository, `make desktop-test` and `make android-test` run the
  rest.
