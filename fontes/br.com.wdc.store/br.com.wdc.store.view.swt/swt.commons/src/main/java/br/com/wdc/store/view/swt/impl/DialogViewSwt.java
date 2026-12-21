package br.com.wdc.store.view.swt.impl;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;

import br.com.wdc.store.view.swt.AbstractViewSwt;
import br.com.wdc.store.view.swt.SwtApp;
import br.com.wdc.store.view.swt.theme.Theme;

/**
 * An application dialog (a confirmation, an alert): a modal shell over the application's, which the root view opens
 * while its scope is the root's {@code dialog}. Its composite is the shell, so releasing the view disposes it. Nothing
 * waits for it: the user answers once, with a button or by closing the shell any other way (its close box, Escape),
 * which is the dialog's {@link #dismissed} answer; the answer goes to the presenters as an action of the view, the
 * shell hides at once, and the root lets it go when its scope leaves.
 */
public abstract class DialogViewSwt extends AbstractViewSwt {

    /** The width the message wraps at. */
    private static final int MESSAGE_WIDTH = 360;

    private Label accentBar;
    private Label titleLabel;
    private Label messageLabel;
    private boolean built;
    private boolean shown;
    private boolean answered;

    protected DialogViewSwt(String name, SwtApp app) {
        super(name, app, new Shell(app.getShell(), SWT.DIALOG_TRIM | SWT.APPLICATION_MODAL));
        this.shell().addListener(SWT.Close, event -> {
            // The root takes the shell away once the scope leaves; closing it is the dialog's own answer
            event.doit = false;
            this.answer("dismissed", this::dismissed);
        });
    }

    private Shell shell() {
        return (Shell) this.element;
    }

    /** The answer when the dialog is closed with no button. */
    protected abstract void dismissed();

    /** Makes the buttons in the bar; returns the default one (Enter). */
    protected abstract Button createButtons(Composite bar);

    /** The title as the user reads it. */
    protected abstract String titleText();

    /** The message as the user reads it. */
    protected abstract String messageText();

    /** The colour of the band over the title, and of the title. */
    protected abstract Color accent();

    /** A button of the bar that answers with {@code action}. */
    protected Button button(Composite bar, String text, Runnable action) {
        var button = new Button(bar, SWT.PUSH);
        button.setText(text);
        button.setFont(Theme.FONT_BODY);
        var data = new GridData(SWT.FILL, SWT.CENTER, false, false);
        data.widthHint = Math.max(96, button.computeSize(SWT.DEFAULT, SWT.DEFAULT).x + Theme.SPACING_MD);
        button.setLayoutData(data);
        button.addListener(SWT.Selection, event -> this.answer(text, action));
        return button;
    }

    /** Once: the shell hides, and the answer goes to the presenters' thread. */
    private void answer(String context, Runnable action) {
        if (this.answered) {
            return;
        }
        this.answered = true;
        var shell = this.shell();
        if (!shell.isDisposed()) {
            shell.setVisible(false);
        }
        this.safeAction(this.instanceId + " " + context, () -> {
            if (action != null) {
                action.run();
            }
        });
    }

    @Override
    public void doUpdate() {
        var shell = this.shell();
        if (!this.built) {
            this.build(shell);
            this.built = true;
        }
        var accent = this.accent();
        this.accentBar.setBackground(accent);
        this.titleLabel.setForeground(accent);
        var title = this.titleText();
        shell.setText(title);
        this.titleLabel.setText(title);
        this.messageLabel.setText(this.messageText());
        this.placeAndOpen();
    }

    /** The root view shows it: the shell opens once its content is drawn. */
    public void show() {
        this.shown = true;
        this.placeAndOpen();
    }

    /** The root view no longer shows it (its release follows). */
    public void hide() {
        this.shown = false;
        var shell = this.shell();
        if (!shell.isDisposed()) {
            shell.setVisible(false);
        }
    }

    private void placeAndOpen() {
        var shell = this.shell();
        if (!this.shown || !this.built || this.answered || shell.isDisposed()) {
            return;
        }
        var parent = this.app.getShell();
        var size = shell.computeSize(SWT.DEFAULT, SWT.DEFAULT, true);
        var bounds = parent.getBounds();
        shell.setBounds(bounds.x + (bounds.width - size.x) / 2, bounds.y + (bounds.height - size.y) / 3, size.x,
                size.y);
        shell.layout(true, true);
        if (!shell.isVisible()) {
            shell.open();
        }
    }

    private void build(Shell shell) {
        shell.setBackground(Theme.BG_WHITE);
        shell.setBackgroundMode(SWT.INHERIT_DEFAULT);
        var layout = new GridLayout(1, false);
        layout.marginWidth = 0;
        layout.marginHeight = 0;
        layout.verticalSpacing = 0;
        shell.setLayout(layout);

        this.accentBar = new Label(shell, SWT.NONE);
        var barData = new GridData(SWT.FILL, SWT.TOP, true, false);
        barData.heightHint = Theme.SPACING_SM;
        this.accentBar.setLayoutData(barData);

        var body = new Composite(shell, SWT.NONE);
        var bodyLayout = new GridLayout(1, false);
        bodyLayout.marginWidth = Theme.SPACING_LG;
        bodyLayout.marginHeight = Theme.SPACING_LG;
        bodyLayout.verticalSpacing = Theme.SPACING_MD;
        body.setLayout(bodyLayout);
        body.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));

        this.titleLabel = new Label(body, SWT.WRAP);
        this.titleLabel.setFont(Theme.FONT_HEADER_BOLD);
        this.titleLabel.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false));

        this.messageLabel = new Label(body, SWT.WRAP);
        this.messageLabel.setFont(Theme.FONT_BODY);
        this.messageLabel.setForeground(Theme.FG_TEXT_DARK);
        var messageData = new GridData(SWT.FILL, SWT.TOP, true, false);
        messageData.widthHint = MESSAGE_WIDTH;
        this.messageLabel.setLayoutData(messageData);

        var buttonBar = new Composite(body, SWT.NONE);
        var barLayout = new GridLayout(1, false);
        barLayout.marginWidth = 0;
        barLayout.marginHeight = 0;
        barLayout.horizontalSpacing = Theme.SPACING_SM;
        buttonBar.setLayout(barLayout);
        buttonBar.setLayoutData(new GridData(SWT.END, SWT.TOP, true, false));
        var defaultButton = this.createButtons(buttonBar);
        barLayout.numColumns = buttonBar.getChildren().length;
        shell.setDefaultButton(defaultButton);
    }
}
