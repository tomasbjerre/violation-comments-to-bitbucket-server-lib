package se.bjurr.violations.comments.bitbucketserver.lib.client.model;

public class BitbucketServerTask {
  private final Integer id;

  private final String text;

  private final Integer version;

  public BitbucketServerTask(Integer id, String text) {
    this(id, text, null);
  }

  public BitbucketServerTask(Integer id, String text, Integer version) {
    this.text = text;
    this.id = id;
    this.version = version;
  }

  public Integer getId() {
    return id;
  }

  public String getText() {
    return text;
  }

  public Integer getVersion() {
    return version;
  }
}
