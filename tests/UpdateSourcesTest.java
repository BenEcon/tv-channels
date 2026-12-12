package app.publictv.tv;

public final class UpdateSourcesTest {
    static void equal(Object expected,Object actual) {
        if(!expected.equals(actual))throw new AssertionError("Expected "+expected+", got "+actual);
    }
    public static void main(String[] args) {
        equal("server",UpdateSources.catalogSource("",""));
        equal("github",UpdateSources.catalogSource("",UpdateSources.GITHUB_CATALOG));
        equal("github",UpdateSources.catalogSource("",UpdateSources.GITHUB_MIRROR));
        equal("custom",UpdateSources.catalogSource("","https://example.org/channels.json"));
        equal("server",UpdateSources.catalogSource("server","https://example.org/channels.json"));
        String[] github=UpdateSources.catalogUrls("github","");
        equal(2,github.length);equal(UpdateSources.GITHUB_CATALOG,github[0]);
        equal(UpdateSources.GITHUB_MIRROR,github[1]);
        String[] server=UpdateSources.catalogUrls("server","");
        equal(1,server.length);equal(UpdateSources.SERVER_CATALOG,server[0]);
        equal("https://example.org/channels.json",UpdateSources.catalogUrls("custom","https://example.org/channels.json")[0]);
        try{UpdateSources.catalogUrls("custom","");throw new AssertionError("Empty custom source accepted");}
        catch(IllegalArgumentException expected){}
        System.out.println("PASS source migration, isolated selection and GitHub fallback");
    }
}
