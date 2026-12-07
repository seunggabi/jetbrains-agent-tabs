package seunggabi;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BranchTitleInfoProviderTest {
  private static final String RE = "^feature/([A-Z]+-[0-9]+)_(.+)$";

  @Test void shortensWithRegexAndReplacement() {
    assertEquals("PROJ-123 add-login", BranchTitleInfoProvider.alias("feature/PROJ-123_add-login", RE, "$1 $2"));
    assertEquals("feature/PROJ-123_add-login", BranchTitleInfoProvider.alias("feature/PROJ-123_add-login", RE, "$0"));
  }

  @Test void keepsFullNameWhenBlankNonMatchingOrInvalid() {
    assertEquals("feature/PROJ-123_x", BranchTitleInfoProvider.alias("feature/PROJ-123_x", "", "$1"));
    assertEquals("main", BranchTitleInfoProvider.alias("main", RE, "$1 $2"));
    assertEquals("feature/a", BranchTitleInfoProvider.alias("feature/a", "([", "$1"));
    assertEquals("feature/a", BranchTitleInfoProvider.alias("feature/a", "feature/(.+)", "$9")); // bad group reference
  }

  @Test void replacesOnlyTheFirstMatch() {
    assertEquals("x-b-a", BranchTitleInfoProvider.alias("a-b-a", "a", "x"));
  }

  @Test void titleStatusWaitingWinsOverWorking() {
    assertEquals("❓", BranchTitleInfoProvider.titleStatus(List.of("⏳ main", "❓ feature", "zsh")));
    assertEquals("❓", BranchTitleInfoProvider.titleStatus(List.of("❓ a", "⏳ b")));
  }

  @Test void titleStatusWorkingOrDone() {
    assertEquals("⏳", BranchTitleInfoProvider.titleStatus(List.of("✓ main", "⏳ feature")));
    assertEquals("✓", BranchTitleInfoProvider.titleStatus(List.of("✓ main", "Local", "build ⏳")));
    assertEquals("✓", BranchTitleInfoProvider.titleStatus(List.of()));
    assertEquals("⏳", BranchTitleInfoProvider.titleStatus(Arrays.asList(null, "⏳ x")));
  }

  @Test void readsBranchFromHead(@TempDir Path dir) throws Exception {
    Files.createDirectories(dir.resolve(".git"));
    Files.writeString(dir.resolve(".git/HEAD"), "ref: refs/heads/feature/x\n");
    assertEquals("feature/x", BranchTitleInfoProvider.branch(dir.toString()));
  }

  @Test void detachedHeadShowsShortHash(@TempDir Path dir) throws Exception {
    Files.createDirectories(dir.resolve(".git"));
    Files.writeString(dir.resolve(".git/HEAD"), "0123456789abcdef0123456789abcdef01234567\n");
    assertEquals("0123456", BranchTitleInfoProvider.branch(dir.toString()));
  }

  @Test void worktreeGitFileIsFollowed(@TempDir Path dir) throws Exception {
    Path gitdir = Files.createDirectories(dir.resolve("main/.git/worktrees/wt"));
    Files.writeString(gitdir.resolve("HEAD"), "ref: refs/heads/release/1.0\n");
    Path wt = Files.createDirectories(dir.resolve("wt"));
    Files.writeString(wt.resolve(".git"), "gitdir: ../main/.git/worktrees/wt\n");
    assertEquals("release/1.0", BranchTitleInfoProvider.branch(wt.toString()));
  }

  @Test void noRepositoryIsEmpty(@TempDir Path dir) {
    assertEquals("", BranchTitleInfoProvider.branch(dir.toString()));
  }
  @Test void gitRepoNeedsReadableHead(@TempDir Path dir) throws Exception {
    assertFalse(BranchTitleInfoProvider.gitRepo(dir.toString()));
    assertFalse(BranchTitleInfoProvider.gitRepo(null));
    Files.createDirectories(dir.resolve(".git"));
    Files.writeString(dir.resolve(".git/HEAD"), "ref: refs/heads/main\n");
    assertTrue(BranchTitleInfoProvider.gitRepo(dir.toString()));
  }

  @Test void gitRepoFollowsWorktreeFile(@TempDir Path dir) throws Exception {
    Path gitdir = Files.createDirectories(dir.resolve("main/.git/worktrees/wt"));
    Files.writeString(gitdir.resolve("HEAD"), "ref: refs/heads/x\n");
    Path wt = Files.createDirectories(dir.resolve("wt"));
    Files.writeString(wt.resolve(".git"), "gitdir: ../main/.git/worktrees/wt\n");
    assertTrue(BranchTitleInfoProvider.gitRepo(wt.toString()));
  }

  @Test void ideaHomeWithoutGitIsHome(@TempDir Path home) throws Exception {
    Path idea = Files.createDirectories(home.resolve("IdeaProjects/IdeaHome"));
    assertTrue(BranchTitleInfoProvider.home(idea.toString(), "IdeaHome", home.toString()));
    assertTrue(BranchTitleInfoProvider.home(idea + "/", "x", home.toString()));
  }

  @Test void welcomeNameWithoutGitIsHome(@TempDir Path dir) {
    assertTrue(BranchTitleInfoProvider.home(dir.toString(), "IntelliJ IDEA Home", "/nowhere"));
  }

  @Test void gitRepoIsNeverHome(@TempDir Path home) throws Exception {
    Path idea = Files.createDirectories(home.resolve("IdeaProjects/IdeaHome/.git"));
    Files.writeString(idea.resolve("HEAD"), "ref: refs/heads/main\n");
    assertFalse(BranchTitleInfoProvider.home(idea.getParent().toString(), "IntelliJ IDEA Home", home.toString()));
  }

  @Test void otherProjectWithoutGitIsNotHome(@TempDir Path home) throws Exception {
    Path other = Files.createDirectories(home.resolve("IdeaProjects/scratch"));
    assertFalse(BranchTitleInfoProvider.home(other.toString(), "scratch", home.toString()));
    assertFalse(BranchTitleInfoProvider.home(null, "scratch", home.toString()));
  }

  @Test void replacementIsCheckedAgainstTheRegexGroups() {
    String re = "^feature/([A-Z]+-[0-9]+)_(.+)$";
    assertNull(BranchTitleInfoProvider.replacementError(re, "$1 $2"));
    assertNull(BranchTitleInfoProvider.replacementError(re, "plain text"));
    assertNotNull(BranchTitleInfoProvider.replacementError(re, "$3"), "only two groups");
    assertNotNull(BranchTitleInfoProvider.replacementError(re, "$1\\"), "trailing backslash");
    assertNull(BranchTitleInfoProvider.replacementError("^(?<ticket>[A-Z]+-[0-9]+)_(.+)$", "${ticket} $2"));
    assertNotNull(BranchTitleInfoProvider.replacementError("^(?<ticket>[A-Z]+-[0-9]+)$", "${other}"));
    assertNull(BranchTitleInfoProvider.replacementError("", "$9"), "no regex: replacement unused");
  }

  @Test void aliasFollowsARegexChange() {
    assertEquals("ABC-1", BranchTitleInfoProvider.alias("feature/ABC-1_x", "^feature/([A-Z]+-[0-9]+)_.*$", "$1"));
    assertEquals("x", BranchTitleInfoProvider.alias("feature/ABC-1_x", "^feature/[A-Z]+-[0-9]+_(.*)$", "$1"), "a new regex is compiled, not the cached one");
  }

  @Test void detachedHeadIsAShortHash() {
    assertTrue(BranchTitleInfoProvider.detached("3e62f89"));
    assertFalse(BranchTitleInfoProvider.detached("main"));
    assertFalse(BranchTitleInfoProvider.detached("feature/3e62f89"));
    assertFalse(BranchTitleInfoProvider.detached("3E62F89"));
  }
}
