package br.com.wdc.store.presentation.presenter.open.login.structs;

import java.io.Serializable;
import java.util.Collection;
import java.util.List;

import br.com.wdc.framework.api.session.SessionStructs.SessionUser;

/** Who is signed in, as the screens greet them. */
public class Subject implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    private String nickName;

    private volatile List<String> roles = List.of();

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getNickName() {
        return nickName;
    }

    public void setNickName(String nickName) {
        this.nickName = nickName;
    }

    /** The names of the user's roles. */
    public List<String> getRoles() {
        return roles;
    }

    public void setRoles(List<String> roles) {
        this.roles = roles == null ? List.of() : List.copyOf(roles);
    }

    /** Whether the user holds any of these roles: what a screen offers; the action checks them again on the server. */
    public boolean holdsAny(Collection<String> wanted) {
        return wanted.stream().anyMatch(roles::contains);
    }

    public static Subject of(SessionUser src) {
        if (src == null) {
            return null;
        }

        Subject tgt = new Subject();
        tgt.id = src.id();
        tgt.nickName = src.name();
        tgt.roles = src.roles();
        return tgt;
    }

}
