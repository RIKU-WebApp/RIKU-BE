package RIKU.server.domains.point.ranking;

public record RankingMember(Long userId, String name, String profileImageUrl, boolean hiddenFromRankingTab) {}
