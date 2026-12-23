package local.salt.netease.model;

/** Immutable Netease account summary. */
public final class Account {
    private final long userId;
    private final String nickname;
    private final boolean vip;

    public Account(long userId, String nickname, boolean vip) {
        this.userId = userId;
        this.nickname = nickname;
        this.vip = vip;
    }

    public long getUserId() {
        return userId;
    }

    public String getNickname() {
        return nickname;
    }

    public boolean isVip() {
        return vip;
    }
}
