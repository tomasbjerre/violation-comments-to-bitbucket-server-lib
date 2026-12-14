package se.bjurr.violations.comments.bitbucketserver.lib.client;

import static java.net.URLEncoder.encode;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.logging.Level.INFO;
import static se.bjurr.violations.lib.util.Utils.isNullOrEmpty;

import com.fasterxml.jackson.annotation.JsonAutoDetect.Visibility;
import com.jayway.jsonpath.JsonPath;
import java.io.File;
import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import net.minidev.json.JSONArray;
import se.bjurr.violations.comments.bitbucketserver.lib.client.BitbucketServerInvoker.Method;
import se.bjurr.violations.comments.bitbucketserver.lib.client.model.BitbucketServerComment;
import se.bjurr.violations.comments.bitbucketserver.lib.client.model.BitbucketServerDiffResponse;
import se.bjurr.violations.comments.bitbucketserver.lib.client.model.BitbucketServerTask;
import se.bjurr.violations.lib.ViolationsLogger;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

public class BitbucketServerClient {
  private static final JsonMapper JSON_MAPPER =
      JsonMapper.builder()
          .changeDefaultVisibility(vc -> vc.withFieldVisibility(Visibility.ANY))
          .disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
          .build();

  private static BitbucketServerInvoker bitbucketServerInvoker = new BitbucketServerInvoker();
  private final ViolationsLogger violationsLogger;

  public static void setBitbucketServerInvoker(
      final BitbucketServerInvoker bitbucketServerInvoker) {
    BitbucketServerClient.bitbucketServerInvoker = bitbucketServerInvoker;
  }

  private final String bitbucketServerBaseUrl;

  private final String bitbucketServerPassword;
  private final String bitbucketServerProject;
  private final Integer bitbucketServerPullRequestId;
  private final String bitbucketServerRepo;
  private final String bitbucketServerUser;
  private final String bitbucketPersonalAccessToken;
  private final ProxyConfig proxyInformation;
  private CertificateConfig certificateConfig = null;

  public BitbucketServerClient(
      final ViolationsLogger violationsLogger,
      final String bitbucketServerBaseUrl,
      final String bitbucketServerProject,
      final String bitbucketServerRepo,
      final Integer bitbucketServerPullRequestId,
      final String bitbucketServerUser,
      final String bitbucketServerPassword,
      final String bitbucketPersonalAccessToken,
      final String keyStorePath,
      final String keyStorePass,
      final String proxyHostNameOrIp,
      final Integer proxyHostPort,
      final String proxyUser,
      final String proxyPassword) {
    this.violationsLogger = violationsLogger;
    if (bitbucketServerBaseUrl.endsWith("/")) {
      this.bitbucketServerBaseUrl =
          bitbucketServerBaseUrl.substring(0, bitbucketServerBaseUrl.length() - 1);
    } else {
      this.bitbucketServerBaseUrl = bitbucketServerBaseUrl;
    }
    this.bitbucketServerProject = bitbucketServerProject;
    this.bitbucketServerPullRequestId = bitbucketServerPullRequestId;
    this.bitbucketServerRepo = bitbucketServerRepo;
    this.bitbucketServerUser = bitbucketServerUser;
    this.bitbucketServerPassword = bitbucketServerPassword;
    this.bitbucketPersonalAccessToken = bitbucketPersonalAccessToken;
    if (!isNullOrEmpty(keyStorePath) && !isNullOrEmpty(keyStorePass)) {
      this.certificateConfig = new CertificateConfig(keyStorePath, keyStorePass);
    }
    this.proxyInformation =
        new ProxyConfig(proxyHostNameOrIp, proxyHostPort, proxyUser, proxyPassword);
  }

  private String getBitbucketServerApiBase() {
    return this.bitbucketServerBaseUrl + "/rest/api/1.0";
  }

  private String getBitbucketServerPullRequestBase() {
    return this.getBitbucketServerApiBase()
        + "/projects/"
        + this.bitbucketServerProject
        + "/repos/"
        + this.bitbucketServerRepo
        + "/pull-requests/"
        + this.bitbucketServerPullRequestId;
  }

  private <T> T invokeAndParse(
      final String url, final Method method, final String postContent, final String jsonPath) {
    final String json = this.doInvokeUrl(url, method, postContent);

    try {
      return JsonPath.read(json, jsonPath);
    } catch (final Exception e) {
      throw new RuntimeException(
          "Unable to parse diff response from " + url + " using " + jsonPath + "\n\n" + json, e);
    }
  }

  public List<String> pullRequestChanges() {
    final String url = this.getBitbucketServerPullRequestBase() + "/changes?limit=999999";
    final String json = this.doInvokeUrl(url, Method.GET, null);

    final String jsonPath = "$..path.toString";
    try {
      final List<String> response = JsonPath.read(json, jsonPath);
      if (response.isEmpty()) {
        this.violationsLogger.log(
            INFO,
            "Found no changed files from "
                + url
                + " with JSONPath "
                + jsonPath
                + " in JSON:\n"
                + json);
      }
      return response;
    } catch (final Exception e) {
      throw new RuntimeException(
          "Unable to parse diff response from " + url + " using " + jsonPath + "\n\n" + json, e);
    }
  }

  public void pullRequestComment(final String message) {
    final String postContent = "{ \"text\": \"" + this.safeJson(message) + "\"}";
    this.doInvokeUrl(
        this.getBitbucketServerPullRequestBase() + "/comments",
        BitbucketServerInvoker.Method.POST,
        postContent);
  }

  private String doInvokeUrl(final String url, final Method method, final String postContent) {

    if (this.certificateConfig != null) {
      return bitbucketServerInvoker.invokeUrl(
          this.violationsLogger,
          url,
          method,
          postContent,
          this.certificateConfig,
          this.proxyInformation);
    } else if (isNullOrEmpty(this.bitbucketServerUser)
        || isNullOrEmpty(this.bitbucketServerPassword)) {
      return bitbucketServerInvoker.invokeUrl(
          this.violationsLogger,
          url,
          method,
          postContent,
          this.bitbucketPersonalAccessToken,
          this.proxyInformation);
    } else {
      return bitbucketServerInvoker.invokeUrl(
          this.violationsLogger,
          url,
          method,
          postContent,
          this.bitbucketServerUser,
          this.bitbucketServerPassword,
          this.proxyInformation);
    }
  }

  public BitbucketServerComment pullRequestComment(
      final String changedFile, int line, final String message) {
    if (line == 0) {
      line = 1;
    }
    final String commentPostContent =
        "{ \"text\": \""
            + this.safeJson(message)
            + "\", \"anchor\": { \"line\": "
            + line
            + ", \"lineType\": \"ADDED\", \"fileType\": \"TO\", \"path\": \""
            + changedFile
            + "\" }}";

    final Map<?, ?> parsed =
        this.invokeAndParse(
            this.getBitbucketServerPullRequestBase() + "/comments",
            BitbucketServerInvoker.Method.POST,
            commentPostContent,
            "$");

    return this.toBitbucketServerComment(parsed);
  }

  public BitbucketServerComment pullRequestComment(final Long commentId) {
    final String url = this.getBitbucketServerPullRequestBase() + "/comments/" + commentId;

    final Map<?, ?> parsed = this.invokeAndParse(url, BitbucketServerInvoker.Method.GET, null, "$");

    return this.toBitbucketServerComment(parsed);
  }

  public List<BitbucketServerComment> pullRequestComments() {
    final String url = this.getBitbucketServerPullRequestBase() + "/activities?limit=9999";
    return this.getComments(url, "$.values.[*].comment");
  }

  public List<BitbucketServerComment> pullRequestComments(final String changedFile) {
    try {
      final String encodedChangedFile = encode(changedFile, UTF_8.name());
      final String url =
          this.getBitbucketServerPullRequestBase()
              + "/comments?path="
              + encodedChangedFile
              + "&limit=999999&anchorState=ALL";
      return this.getComments(url, "$.values[*]");
    } catch (final UnsupportedEncodingException e) {
      throw new RuntimeException(e.getMessage(), e);
    }
  }

  private List<BitbucketServerComment> getComments(final String url, final String jsonPath) {

    final String json = this.doInvokeUrl(url, Method.GET, null);
    List<Map<?, ?>> parsed;
    try {
      parsed = JsonPath.read(json, jsonPath);
    } catch (final Exception e) {
      throw new RuntimeException(
          "Unable to parse diff response from " + url + " using " + jsonPath + "\n\n" + json, e);
    }

    if (parsed.isEmpty()) {
      this.violationsLogger.log(
          INFO, "Found no comments from " + url + " with JSONPath " + jsonPath);
    }

    return this.toBitbucketServerComments(parsed);
  }

  public BitbucketServerDiffResponse pullRequestDiff(final String path) {
    final String url = this.getBitbucketServerPullRequestBase() + "/diff/" + path;
    final String json = this.doInvokeUrl(url, BitbucketServerInvoker.Method.GET, null);
    try {
      final BitbucketServerDiffResponse diff =
          JSON_MAPPER.readValue(json, BitbucketServerDiffResponse.class);
      if (diff.getDiffs().isEmpty()) {
        this.violationsLogger.log(INFO, "Found no diffs from " + url + " in JSON:\n" + json);
      }
      return diff;
    } catch (final Exception e) {
      throw new RuntimeException("Unable to parse diff response from " + url + "\n\n" + json, e);
    }
  }

  public void pullRequestRemoveComment(final Integer commentId, final Integer commentVersion) {
    this.doInvokeUrl(
        this.getBitbucketServerPullRequestBase()
            + "/comments/"
            + commentId
            + "?version="
            + commentVersion,
        BitbucketServerInvoker.Method.DELETE,
        null);
  }

  /**
   * Bitbucket Server 9.4 removed the flat {@code /rest/api/1.0/tasks} endpoints in favour of {@code
   * .../pull-requests/{pullRequestId}/blocker-comments}: a task is now just a regular pull request
   * comment with {@code severity: BLOCKER}, created/updated/removed through that path instead of a
   * separate "task" resource. Updating or removing one requires its current {@code version}, which
   * {@link BitbucketServerTask} already carries from when it was parsed out of a comment's replies
   * (see {@link #toBitbucketServerTasks(List)}).
   */
  public void removeTask(final BitbucketServerTask task) {
    this.doInvokeUrl(
        this.getBitbucketServerPullRequestBase()
            + "/blocker-comments/"
            + task.getId()
            + "?version="
            + task.getVersion(),
        BitbucketServerInvoker.Method.DELETE,
        null);
  }

  public void resolveTask(final BitbucketServerTask task) {
    this.doInvokeUrl(
        this.getBitbucketServerPullRequestBase() + "/blocker-comments/" + task.getId(),
        BitbucketServerInvoker.Method.PUT,
        "{ \"state\": \"RESOLVED\", \"version\": " + task.getVersion() + " }");
  }

  public void commentCreateTask(
      final BitbucketServerComment comment, final String changedFile, final int line) {
    final String changedFileName = new File(changedFile).getName();

    final String taskPostContent =
        "{ \"parent\": { \"id\": "
            + comment.getId()
            + " }, \"text\": \"[Violation] "
            + changedFileName
            + " L"
            + line
            + "\" }";

    this.doInvokeUrl(
        this.getBitbucketServerPullRequestBase() + "/blocker-comments",
        Method.POST,
        taskPostContent);
  }

  String safeJson(final String message) {
    return message
        .replaceAll("\\\\", "\\\\\\\\")
        .replaceAll("\"", "")
        .replaceAll("\n", "\\\\n")
        .replaceAll("\t", "    ");
  }

  private List<BitbucketServerComment> toBitbucketServerComments(final List<Map<?, ?>> parsed) {
    final List<BitbucketServerComment> transformed = new ArrayList<>();
    for (final Map<?, ?> from : parsed) {
      transformed.add(this.toBitbucketServerComment(from));
    }
    return transformed;
  }

  private BitbucketServerComment toBitbucketServerComment(final Map<?, ?> parsed) {
    final Integer id = (Integer) parsed.get("id");
    if (id == null) {
      throw new NullPointerException("id");
    }

    List<Map<?, ?>> subComments = new ArrayList<>();
    final List<?> jsonArraySubComments = (JSONArray) parsed.get("comments");
    if (jsonArraySubComments != null) {
      subComments = Arrays.asList(jsonArraySubComments.toArray(new Map<?, ?>[0]));
    }

    final List<BitbucketServerTask> bitbucketServerTasks = this.toBitbucketServerTasks(subComments);
    final List<BitbucketServerComment> bitbucketServerSubComments =
        this.toBitbucketServerComments(subComments);

    final Integer version = (Integer) parsed.get("version");
    final String text = (String) parsed.get("text");
    final BitbucketServerComment comment = new BitbucketServerComment(version, text, id);

    comment.setTasks(bitbucketServerTasks);
    comment.setComments(bitbucketServerSubComments);

    return comment;
  }

  /**
   * Bitbucket Server 9.4 removed the flat {@code /rest/api/1.0/tasks} resource, along with the
   * {@code tasks} field it used to populate on a comment's JSON. A task is now just a reply comment
   * with {@code severity: "BLOCKER"}, so an open task is any sub-comment with that severity whose
   * {@code state} is not {@code RESOLVED}.
   */
  private List<BitbucketServerTask> toBitbucketServerTasks(final List<Map<?, ?>> subComments) {
    final List<BitbucketServerTask> bitbucketServerTasks = new ArrayList<>();

    for (final Map<?, ?> subComment : subComments) {
      if (this.isOpenTask(subComment)) {
        bitbucketServerTasks.add(this.toBitbucketServerTask(subComment));
      }
    }

    return bitbucketServerTasks;
  }

  private boolean isOpenTask(final Map<?, ?> subComment) {
    return "BLOCKER".equals(subComment.get("severity"))
        && !"RESOLVED".equals(subComment.get("state"));
  }

  private BitbucketServerTask toBitbucketServerTask(final Map<?, ?> parsed) {
    final Integer id = (Integer) parsed.get("id");
    final String text = (String) parsed.get("text");
    final Integer version = (Integer) parsed.get("version");
    return new BitbucketServerTask(id, text, version);
  }
}
