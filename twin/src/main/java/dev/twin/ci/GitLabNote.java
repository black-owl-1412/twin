package dev.twin.ci;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

/**
 * Posts the summary as a note on the merge request: {@code POST /projects/:id/merge_requests/:iid/notes}.
 *
 * <p>Everything comes from GitLab's predefined CI variables, except {@code GITLAB_TOKEN}: a project access token
 * with the {@code api} scope, stored as a masked CI/CD variable, never in the repository.
 */
public final class GitLabNote {

    private final HttpClient http =
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final URI notesUri;
    private final String token;

    public GitLabNote(String apiUrl, String projectId, String mergeRequestIid, String token) {
        this.notesUri = URI.create(apiUrl + "/projects/" + projectId + "/merge_requests/" + mergeRequestIid + "/notes");
        this.token = token;
    }

    /** From {@code CI_API_V4_URL}, {@code CI_PROJECT_ID}, {@code CI_MERGE_REQUEST_IID} and {@code GITLAB_TOKEN}. */
    public static GitLabNote fromEnvironment(Map<String, String> env) {
        for (String name : new String[] {"CI_API_V4_URL", "CI_PROJECT_ID", "CI_MERGE_REQUEST_IID", "GITLAB_TOKEN"}) {
            if (env.getOrDefault(name, "").isBlank()) {
                throw new IllegalStateException(name + " is not set (is this a merge request pipeline?)");
            }
        }
        return new GitLabNote(
                env.get("CI_API_V4_URL"),
                env.get("CI_PROJECT_ID"),
                env.get("CI_MERGE_REQUEST_IID"),
                env.get("GITLAB_TOKEN"));
    }

    public void post(String markdown) throws IOException, InterruptedException {
        String body =
                new ObjectMapper().createObjectNode().put("body", markdown).toString();
        var request = HttpRequest.newBuilder(notesUri)
                .timeout(Duration.ofSeconds(30))
                .header("PRIVATE-TOKEN", token)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        var response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 201) {
            // The response body is GitLab's error message; the token is never printed.
            throw new IOException("GitLab answered HTTP " + response.statusCode() + ": " + response.body());
        }
    }
}
