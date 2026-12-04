package com.frostwire.gui.searchfield;

import com.frostwire.gui.searchfield.PromptSupport.FocusBehavior;
import com.frostwire.gui.theme.SkinTextFieldBackgroundPainter;
import java.awt.*;
import java.awt.Component.BaselineResizeBehavior;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.geom.Rectangle2D;
import java.lang.reflect.Method;
import java.util.Objects;
import java.util.function.Function;
import javax.accessibility.Accessible;
import javax.swing.*;
import javax.swing.border.Border;
import javax.swing.plaf.TextUI;
import javax.swing.plaf.synth.SynthTextFieldUI;
import javax.swing.text.*;
import javax.swing.text.DefaultHighlighter.DefaultHighlightPainter;
import javax.swing.text.Position.Bias;

/**
 * Abstract {@link TextUI} class that delegates most work to another {@link TextUI} and additionally
 * renders a prompt text as specified in the {@link JTextComponent}s client properties by {@link
 * PromptSupport}.
 *
 * <p>Subclasses of this class must provide a prompt component used for rendering the prompt text.
 *
 * @author Peter Weishapl (petw@gmx.net)
 */
public abstract class PromptTextUI extends TextUI {
  private static final FocusHandler focusHandler = new FocusHandler();

  /** Delegate the hard work to this object. */
  private final TextUI delegate;

  private final SkinTextFieldBackgroundPainter backgroundPainter;
  private final Bias[] discardBias = new Bias[1];

  /** This component ist painted when rendering the prompt text. */
  private JTextComponent promptComponent;

  /** Creates a new {@link PromptTextUI} which delegates most work to another {@link TextUI}. */
  PromptTextUI(TextUI delegate) {
    this.delegate = delegate;
    this.backgroundPainter =
        new SkinTextFieldBackgroundPainter(SkinTextFieldBackgroundPainter.State.Enabled);
  }

  /** Creates a component which should be used to render the prompt text. */
  protected abstract JTextComponent createPromptComponent();

  /**
   * Calls TextUI#installUI(JComponent) on the delegate and installs a focus listener on <code>c
   * </code> which repaints the component when it gains or loses the focus.
   */
  public void installUI(JComponent c) {
    boolean lafIsSynth =
        UIManager.getLookAndFeel() instanceof javax.swing.plaf.synth.SynthLookAndFeel;
    /*  ►  Always install the delegate UNLESS it is a Synth UI on a non‑Synth L&F  */
    if (lafIsSynth || !(delegate instanceof javax.swing.plaf.synth.SynthTextFieldUI)) {
      delegate.installUI(c); // <-- ensures editor & sizes are initialised
    }

    // add focus listener only once the delegate is installed
    if (lafIsSynth) {
      JTextComponent txt = (JTextComponent) c;
      txt.addFocusListener(focusHandler);
    }
  }

  /** Delegates, then uninstalls the focus listener. */
  public void uninstallUI(JComponent c) {
    boolean lafIsSynth =
        UIManager.getLookAndFeel() instanceof javax.swing.plaf.synth.SynthLookAndFeel;

    if (lafIsSynth || !(delegate instanceof javax.swing.plaf.synth.SynthTextFieldUI)) {
      delegate.uninstallUI(c);
    }
    c.removeFocusListener(focusHandler);
    promptComponent = null;
  }

  /**
   * Creates a label component, if none has already been created. Sets the prompt components
   * properties to reflect the given {@link JTextComponent}s properties and returns it.
   *
   * @return the adjusted prompt component
   */
  JTextComponent getPromptComponent(JTextComponent txt) {
    if (promptComponent == null) {
      promptComponent = createPromptComponent();
      /* Install a UI that matches the current Look‑and‑Feel */
      if (UIManager.getLookAndFeel() instanceof javax.swing.plaf.synth.SynthLookAndFeel) {
        promptComponent.setUI(new SynthTextFieldUI()); // Nimbus/Synth path
      } else {
        /* For FlatLaf, Metal, etc. just call updateUI() so Swing picks
        the default (FlatTextFieldUI, BasicTextUI, ...). */
        promptComponent.updateUI();
      }
    }
    String desiredText = null;
    if (txt.isFocusOwner() && PromptSupport.getFocusBehavior(txt) == FocusBehavior.HIDE_PROMPT) {
      desiredText = null;
    } else {
      desiredText = PromptSupport.getPrompt(txt);
    }
    // getPromptComponent() is called from getPreferredSize/getMinimumSize/
    // getMaximumSize/paint during layout validation. Rewriting the prompt
    // document on every call fires remove+insert document events and their
    // listener cascades; only touch the component when a value truly changes.
    String currentText = promptComponent.getText();
    if (!Objects.equals(
        desiredText == null ? "" : desiredText, currentText == null ? "" : currentText)) {
      promptComponent.setText(desiredText);
    }
    if (promptComponent.getHighlighter() != null) {
      promptComponent.getHighlighter().removeAllHighlights();
    }
    if (txt.isFocusOwner()
        && PromptSupport.getFocusBehavior(txt) == FocusBehavior.HIGHLIGHT_PROMPT) {
      promptComponent.setForeground(txt.getSelectedTextColor());
      try {
        promptComponent
            .getHighlighter()
            .addHighlight(
                0,
                promptComponent.getText().length(),
                new DefaultHighlightPainter(txt.getSelectionColor()));
      } catch (BadLocationException e) {
        e.printStackTrace();
      }
    } else {
      promptComponent.setForeground(PromptSupport.getForeground(txt));
    }
    Font desiredFont =
        PromptSupport.getFontStyle(txt) == null
            ? txt.getFont()
            : txt.getFont().deriveFont(PromptSupport.getFontStyle(txt));
    if (!desiredFont.equals(promptComponent.getFont())) {
      promptComponent.setFont(desiredFont);
    }
    Color desiredBackground = PromptSupport.getBackground(txt);
    if (!desiredBackground.equals(promptComponent.getBackground())) {
      promptComponent.setBackground(desiredBackground);
    }
    syncPromptProperties(txt, promptComponent);
    return promptComponent;
  }

  /**
   * Copies the field's enabled, opaque, bounds, border, selection, editable and margin state, only
   * what changed: this runs on every size query, and setMargin invalidates the prompt's layout even
   * when the insets are equal (frostwire/frostwire#1410).
   */
  static void syncPromptProperties(JTextComponent txt, JTextComponent promptComponent) {
    if (promptComponent.isEnabled() != txt.isEnabled()) {
      promptComponent.setEnabled(txt.isEnabled());
    }
    if (promptComponent.isOpaque() != txt.isOpaque()) {
      promptComponent.setOpaque(txt.isOpaque());
    }
    Rectangle desiredBounds = txt.getBounds();
    if (!desiredBounds.equals(promptComponent.getBounds())) {
      promptComponent.setBounds(desiredBounds);
    }
    Border desiredBorder = txt.getBorder();
    if (desiredBorder != promptComponent.getBorder()) {
      promptComponent.setBorder(desiredBorder);
    }
    if (!Objects.equals(promptComponent.getSelectedTextColor(), txt.getSelectedTextColor())) {
      promptComponent.setSelectedTextColor(txt.getSelectedTextColor());
    }
    if (!Objects.equals(promptComponent.getSelectionColor(), txt.getSelectionColor())) {
      promptComponent.setSelectionColor(txt.getSelectionColor());
    }
    if (promptComponent.isEditable() != txt.isEditable()) {
      promptComponent.setEditable(txt.isEditable());
    }
    if (!Objects.equals(promptComponent.getMargin(), txt.getMargin())) {
      promptComponent.setMargin(txt.getMargin());
    }
  }

  /**
   * When {@link #shouldPaintPrompt(JTextComponent)} returns true, the prompt component is retrieved
   * by calling {@link #getPromptComponent(JTextComponent)} and it's preferred size is returned.
   * Otherwise super.getPreferredSize(JComponent) is called.
   */
  public Dimension getPreferredSize(JComponent c) {
    JTextComponent txt = (JTextComponent) c;
    if (shouldPaintPrompt(txt)) {
      return getPromptComponent(txt).getPreferredSize();
    }
    return delegate.getPreferredSize(c);
  }

  /**
   * Delegates painting when {@link #shouldPaintPrompt(JTextComponent)} returns false. Otherwise the
   * prompt component is retrieved by calling {@link #getPromptComponent(JTextComponent)} and
   * painted. Then the caret of the given text component is painted.
   */
  public void paint(Graphics g, final JComponent c) {
    JTextComponent txt = (JTextComponent) c;
    if (shouldPaintPrompt(txt)) {
      paintPromptComponent(g, txt);
    } else {
      int w = c.getWidth();
      int h = c.getHeight();
      backgroundPainter.paint((Graphics2D) g, c, w, h);
      delegate.paint(g, c);
    }
  }

  private void paintPromptComponent(Graphics g, JTextComponent txt) {
    JTextComponent lbl = getPromptComponent(txt);
    lbl.paint(g);
    if (txt.getCaret() != null) {
      txt.getCaret().paint(g);
    }
  }

  /**
   * Returns if the prompt or the text field should be painted, depending on the state of <code>txt
   * </code>.
   *
   * @return true when <code>txt</code> contains not text, otherwise false
   */
  private boolean shouldPaintPrompt(JTextComponent txt) {
    return txt.getText() == null || txt.getText().length() == 0;
  }

  /**
   * Calls super.update(Graphics, JComponent), which in turn calls the paint method of this object.
   */
  public void update(Graphics g, JComponent c) {
    super.update(g, c);
  }

  /**
   * Delegate when {@link #shouldPaintPrompt(JTextComponent)} returns false. Otherwise get the
   * prompt component's UI and delegate to it. This ensures that the {@link Caret} is painted on the
   * correct position (this is important when the text is centered, so that the caret will not be
   * painted inside the label text)
   */
  @Override
  public Rectangle2D modelToView2D(JTextComponent t, int pos, Bias bias)
      throws BadLocationException {
    // null is a valid answer: the field has no size yet (BasicTextUI has no visible editor
    // rectangle), as when the input method asks where the text is before the first layout
    // (Icebase #3f551650418a, #77a49f4595e1, #81d2da1eec70, #f473c4f738fc: NullPointerException).
    if (shouldPaintPrompt(t)) {
      return bounds(getPromptComponent(t).getUI().modelToView2D(t, pos, bias));
    } else {
      try {
        return bounds(delegate.modelToView2D(t, pos, bias));
      } catch (NullPointerException npe) {
        return delegate.modelToView2D(t, pos, bias);
      }
    }
  }

  /** The integer bounds of {@code r}, or null when there is none. */
  static Rectangle2D bounds(Rectangle2D r) {
    return r == null ? null : r.getBounds();
  }

  // ********************* Delegate methods *************************///
  // ****************************************************************///

  /** Delegates to the wrapped UI. */
  public boolean contains(JComponent c, int x, int y) {
    return delegate.contains(c, x, y);
  }

  /** Delegates to the wrapped UI. */
  public void damageRange(JTextComponent t, int p0, int p1, Bias firstBias, Bias secondBias) {
    delegate.damageRange(t, p0, p1, firstBias, secondBias);
  }

  /** Delegates to the wrapped UI. */
  public void damageRange(JTextComponent t, int p0, int p1) {
    delegate.damageRange(t, p0, p1);
  }

  /**
   * Delegates to the wrapped UI's {@code equals}, so this wrapper compares equal to whatever the
   * delegate equals (note that this is not symmetric).
   */
  public boolean equals(Object obj) {
    return delegate.equals(obj);
  }

  /** Delegates to the wrapped UI. */
  public Accessible getAccessibleChild(JComponent c, int i) {
    return delegate.getAccessibleChild(c, i);
  }

  /** Delegates to the wrapped UI. */
  public int getAccessibleChildrenCount(JComponent c) {
    return delegate.getAccessibleChildrenCount(c);
  }

  /** Delegates to the wrapped UI. */
  public EditorKit getEditorKit(JTextComponent t) {
    return delegate.getEditorKit(t);
  }

  @Override
  public Dimension getMinimumSize(JComponent c) {
    JTextComponent txt = (JTextComponent) c;
    if (shouldPaintPrompt(txt)) {
      return getPromptComponent(txt).getMinimumSize();
    }
    return safeSize(delegate::getMinimumSize, c);
  }

  @Override
  public Dimension getMaximumSize(JComponent c) {
    JTextComponent txt = (JTextComponent) c;
    if (shouldPaintPrompt(txt)) {
      return getPromptComponent(txt).getMaximumSize();
    }
    return safeSize(delegate::getMaximumSize, c);
  }

  /**
   * Delegates to the wrapped UI. When the delegate answers {@code -1} (as {@code BasicTextUI} does
   * until it has painted once, which happens while the empty field paints its prompt instead) the
   * next position is computed directly from the delegate's root view, or {@code pos} is returned
   * when the field has no inner area yet, so that caret movement never receives {@code -1}.
   */
  public int getNextVisualPositionFrom(
      JTextComponent t, int pos, Bias b, int direction, Bias[] biasRet)
      throws BadLocationException {
    int next = delegate.getNextVisualPositionFrom(t, pos, b, direction, biasRet);
    if (next != -1) {
      return next;
    }
    // BasicTextUI answers -1 until it has painted once, and paint() draws the prompt instead of
    // the delegate while the field is empty. A Shift+arrow then moved the caret's dot to -1 and
    // DefaultCaret threw StateInvariantError (frostwire/frostwire#1560). Ask the delegate's views
    // directly, the way BasicTextUI does once painted.
    Rectangle alloc = SwingUtilities.calculateInnerArea(t, null);
    if (alloc.width <= 0 || alloc.height <= 0) {
      return pos;
    }
    Document doc = t.getDocument();
    if (doc instanceof AbstractDocument) {
      ((AbstractDocument) doc).readLock();
    }
    try {
      View rootView = delegate.getRootView(t);
      rootView.setSize(alloc.width, alloc.height);
      return rootView.getNextVisualPositionFrom(pos, b, alloc, direction, biasRet);
    } finally {
      if (doc instanceof AbstractDocument) {
        ((AbstractDocument) doc).readUnlock();
      }
    }
  }

  /** Delegates to the wrapped UI. */
  public View getRootView(JTextComponent t) {
    return delegate.getRootView(t);
  }

  /** Delegates to the wrapped UI. */
  public String getToolTipText2D(JTextComponent t, Point pt) {
    return delegate.getToolTipText2D(t, pt);
  }

  /** Returns the wrapped UI's hash code, consistent with {@link #equals(Object)}. */
  public int hashCode() {
    return delegate.hashCode();
  }

  /** Returns this class name followed by the wrapped UI's {@code toString} in parentheses. */
  public String toString() {
    return String.format("%s (%s)", getClass().getName(), delegate.toString());
  }

  /** Delegates to the wrapped UI. */
  public int viewToModel2D(JTextComponent t, Point pt, Bias[] biasReturn) {
    return delegate.viewToModel2D(t, pt, biasReturn);
  }

  /** Delegates to the wrapped UI, discarding the returned bias. */
  public int viewToModel2D(JTextComponent t, Point pt) {
    return delegate.viewToModel2D(t, pt, discardBias);
  }

  /**
   * Tries to call ComponentUI#getBaseline(int, int) on the delegate via Reflection. Workaround to
   * maintain compatibility with Java 5. Ideally we should also override {@link
   * #getBaselineResizeBehavior(JComponent)}, but that's impossible since the {@link
   * BaselineResizeBehavior} class, which does not exist in Java 5, is involved.
   *
   * @return the baseline, or -2 if <code>getBaseline</code> could not be invoked on the delegate.
   */
  public int getBaseline(JComponent c, int width, int height) {
    try {
      Method m =
          delegate.getClass().getMethod("getBaseline", JComponent.class, int.class, int.class);
      Object o = m.invoke(delegate, c, width, height);
      return (Integer) o;
    } catch (Exception ex) {
      // ignore
      return -2;
    }
  }

  /** Executes the supplier, falls back to preferredSize when the delegate is dead. */
  private Dimension safeSize(Function<JComponent, Dimension> f, JComponent c) {
    try {
      return f.apply(c);
    } catch (NullPointerException ex) { // delegate.editor is null
      return delegate.getPreferredSize(c);
    }
  }

  /** Repaint the {@link TextComponent} when it loses or gains the focus. */
  private static final class FocusHandler extends FocusAdapter {
    public void focusGained(FocusEvent e) {
      e.getComponent().repaint();
    }

    public void focusLost(FocusEvent e) {
      e.getComponent().repaint();
    }
  }
}
