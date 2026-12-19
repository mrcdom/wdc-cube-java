package br.com.wdc.store.presentation.presenter.open.login.structs;

import java.io.Serializable;

import br.com.wdc.store.api.session.SessionStructs.SessionUser;

/** Who is signed in, as the screens greet them. */
public class Subject implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    private String nickName;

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

    public static Subject of(SessionUser src) {
        if (src == null) {
            return null;
        }

        Subject tgt = new Subject();
        tgt.id = src.id();
        tgt.nickName = src.name();
        return tgt;
    }

}
