package br.com.wdc.framework.cube.test;

import br.com.wdc.framework.cube.AlertScope;
import br.com.wdc.framework.cube.ConfirmScope;
import br.com.wdc.framework.cube.Dialogs;

/** The dialog on screen, answered or closed as the user would. */
public final class TestDialogs {

    private TestDialogs() {
        super();
    }

    /**
     * The confirmation on screen.
     *
     * @throws AssertionError when another dialog, or none, is on screen
     */
    public static ConfirmScope<?> confirm(Dialogs<?> dialogs) {
        if (!(dialogs.current() instanceof ConfirmScope<?> confirm)) {
            throw new AssertionError("No confirmation on screen, but " + dialogs.current());
        }
        return confirm;
    }

    /**
     * The alert on screen.
     *
     * @throws AssertionError when another dialog, or none, is on screen
     */
    public static AlertScope<?> alert(Dialogs<?> dialogs) {
        if (!(dialogs.current() instanceof AlertScope<?> alert)) {
            throw new AssertionError("No alert on screen, but " + dialogs.current());
        }
        return alert;
    }

    /** Answers the confirmation on screen, yes or no. */
    public static void answer(Dialogs<?> dialogs, boolean yes) {
        var confirm = confirm(dialogs);
        (yes ? confirm.onYes : confirm.onNo).run();
    }

    /** Closes the alert on screen. */
    public static void closeAlert(Dialogs<?> dialogs) {
        alert(dialogs).onClose.run();
    }
}
