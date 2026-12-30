/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.limegroup.gnutella.gui.tables;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.gui.components.transfers.TransferDetailFiles;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.PaddedPanel;
import java.awt.Point;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JViewport;
import javax.swing.KeyStroke;
import javax.swing.LookAndFeel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.plaf.metal.MetalLookAndFeel;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The shared table mediator behind every FrostWire table: adding, removing and selecting rows,
 * header clicks and sorting, and the column menu and preferences. Settings go to the test JVM's own
 * home folder.
 */
class TableMediatorBehaviourTest {
  @Test
  void ordinaryTablesDoNotInstallFileActions() throws Exception {
    LimeJTable table = mediator("MEDIATOR_FILE_ACTIONS").table();
    SwingUtilities.invokeAndWait(
        () ->
            assertSame(
                table.getDefaultRenderer(Object.class),
                table.getDefaultRenderer(TransferDetailFiles.TransferItemHolder.class)));
  }

  @Test
  void ordinaryTablesDoNotInstallUnusedIconActions() throws Exception {
    LimeJTable table = mediator("MEDIATOR_ICON_ACTIONS").table();
    SwingUtilities.invokeAndWait(
        () ->
            assertSame(
                table.getDefaultRenderer(Object.class),
                table.getDefaultRenderer(ActionIconAndNameHolder.class)));
  }

  private static LookAndFeel previous;

  @BeforeAll
  static void metal() throws Exception {
    System.setProperty("java.awt.headless", "true");
    previous = UIManager.getLookAndFeel();
    UIManager.setLookAndFeel(new MetalLookAndFeel());
  }

  @AfterAll
  static void restore() throws Exception {
    UIManager.setLookAndFeel(previous);
  }

  public static final class FruitLine extends AbstractDataLine<String> {
    /** Column ids are stored in the shared table settings, so every mediator gets its own. */
    static volatile String prefix = "MEDIATOR_TEST";

    final LimeTableColumn NAME =
        new LimeTableColumn(0, prefix + "_NAME", "Name", 120, true, String.class);
    final LimeTableColumn LENGTH =
        new LimeTableColumn(1, prefix + "_LENGTH", "Length", 60, true, Integer.class);
    final LimeTableColumn HIDDEN =
        new LimeTableColumn(2, prefix + "_HIDDEN", "Hidden", 40, false, String.class);

    @Override
    public int getColumnCount() {
      return 3;
    }

    @Override
    public LimeTableColumn getColumn(int col) {
      return col == 0 ? NAME : col == 1 ? LENGTH : HIDDEN;
    }

    @Override
    public boolean isDynamic(int col) {
      return false;
    }

    @Override
    public boolean isClippable(int col) {
      return true;
    }

    @Override
    public Object getValueAt(int col) {
      return col == 0 ? initializer : col == 1 ? (Object) initializer.length() : "h";
    }

    @Override
    public int getTypeAheadColumn() {
      return 0;
    }
  }

  static final class FruitModel extends HashBasedDataLineModel<FruitLine, String> {
    private final AtomicReference<Runnable> whileSorting = new AtomicReference<>();

    FruitModel() {
      super(FruitLine.class);
    }

    /** Runs a task on the EDT in the middle of the next background sort. */
    void onceWhileSorting(Runnable task) {
      whileSorting.set(task);
    }

    final Set<String> keysReadOnEdt = ConcurrentHashMap.newKeySet();

    @Override
    protected Object sortKey(FruitLine line, int column) {
      if (SwingUtilities.isEventDispatchThread()) {
        keysReadOnEdt.add(line.getInitializeObject());
      }
      Runnable task = SwingUtilities.isEventDispatchThread() ? null : whileSorting.getAndSet(null);
      if (task != null) {
        GUIMediator.safeInvokeAndWait(task);
      }
      return super.sortKey(line, column);
    }
  }

  static final class FruitMediator extends AbstractTableMediator<FruitModel, FruitLine, String> {
    // the base constructor calls handleNoSelection() before this class's fields exist
    List<String> events;
    int actionKeys;

    String id() {
      return ID;
    }

    FruitMediator(String id) {
      super(id);
      events = new ArrayList<>();
    }

    @Override
    protected void updateSplashScreen() {}

    @Override
    protected void setupConstants() {
      MAIN_PANEL = new PaddedPanel(0);
      DATA_MODEL = new FruitModel();
      TABLE = new LimeJTable(DATA_MODEL);
    }

    @Override
    protected JPopupMenu createPopupMenu() {
      JPopupMenu menu = new JPopupMenu();
      menu.add(new JMenuItem("only item"));
      return menu;
    }

    @Override
    public void handleActionKey() {
      actionKeys++;
    }

    @Override
    public void handleSelection(int row) {
      if (events != null) events.add("selected " + row);
    }

    @Override
    public void handleNoSelection() {
      if (events != null) events.add("none");
    }

    LimeJTable table() {
      return TABLE;
    }

    FruitModel model() {
      return DATA_MODEL;
    }

    void triggerResort() {
      resortNow();
    }

    void leftClickHeader(int x) {
      TABLE.getTableHeader().setSize(TABLE.getColumnModel().getTotalColumnWidth(), 20);
      handleHeaderColumnLeftClick(new Point(x, 5));
    }
  }

  private static FruitMediator mediator(String id, String... fruit) throws Exception {
    FruitMediator[] holder = new FruitMediator[1];
    SwingUtilities.invokeAndWait(
        () -> {
          // the test home keeps the table settings between runs: a fresh id each time
          String unique = id + "_" + Long.toHexString(System.nanoTime());
          FruitLine.prefix = unique;
          holder[0] = new FruitMediator(unique);
          for (String f : fruit) {
            holder[0].add(f);
          }
          holder[0].events.clear();
        });
    return holder[0];
  }

  private static String id(FruitMediator m, String column) {
    return m.id() + "_" + column;
  }

  private static void onEdt(Runnable r) throws Exception {
    SwingUtilities.invokeAndWait(r);
  }

  @Test
  void aNewMediatorHasItsPanelTableAndDefaultRenderers() throws Exception {
    FruitMediator m = mediator("MEDIATOR_TEST_BUILD");
    onEdt(
        () -> {
          assertNotNull(m.getComponent());
          assertEquals(0, m.getSize());
          assertEquals(2, m.table().getColumnCount(), "the third column is hidden by default");
          assertFalse(m.table().isColumnVisible(id(m, "HIDDEN")));
        });
  }

  @Test
  void addedRowsGoToTheEndOrTheRequestedPlace() throws Exception {
    FruitMediator m = mediator("MEDIATOR_TEST_ADD");
    onEdt(
        () -> {
          // add(item) without a place puts the row first
          m.add("fig");
          m.add("apple");
          assertEquals("apple", m.model().get(0).getInitializeObject());
          m.add("kiwi", 1);
          assertEquals(3, m.getSize());
          assertEquals("apple", m.model().get(0).getInitializeObject());
          assertEquals("kiwi", m.model().get(1).getInitializeObject());
          assertEquals("fig", m.model().get(2).getInitializeObject());
          m.add("plum", 99);
          assertEquals("plum", m.model().get(0).getInitializeObject());
          m.addUnsorted("lime");
          assertEquals("lime", m.model().get(0).getInitializeObject());
        });
  }

  @Test
  void aSortedTableInsertsNewRowsInOrder() throws Exception {
    FruitMediator m = mediator("MEDIATOR_TEST_SORTED", "pear", "apple");
    onEdt(
        () -> {
          m.model().sort(0);
          m.model().doResort();
          m.add("fig");
          m.add("zucchini");
          List<String> order = new ArrayList<>();
          for (int i = 0; i < m.getSize(); i++) {
            order.add(m.model().get(i).getInitializeObject());
          }
          assertEquals(List.of("apple", "fig", "pear", "zucchini"), order);
        });
  }

  @Test
  void removeUpdateAndClearWorkOnTheModel() throws Exception {
    FruitMediator m = mediator("MEDIATOR_TEST_REMOVE", "a", "bb", "ccc");
    onEdt(
        () -> {
          m.remove("bb");
          m.remove("not there");
          assertEquals(2, m.getSize());
          m.update("ccc");
          m.clearTable();
          assertEquals(0, m.getSize());
          assertTrue(m.events.contains("none"));
        });
  }

  @Test
  void selectingARowTellsTheMediatorAndTheSelectionCanBeRemoved() throws Exception {
    FruitMediator m = mediator("MEDIATOR_TEST_SELECT", "a", "bb", "ccc");
    onEdt(
        () -> {
          m.setSelectedRow(1);
          assertEquals(1, m.table().getSelectedRow());
          assertTrue(m.events.contains("selected 1"), m.events.toString());
          m.selectRow(2);
          m.selectRow(99);
          assertEquals(2, m.table().getSelectedRows().length);
          m.removeSelection();
          assertEquals(1, m.getSize());
          assertEquals("ccc", m.model().get(0).getInitializeObject());
          assertEquals(-1, m.table().getSelectedRow());
        });
  }

  /** Sorts by a column in the background, as a click on its header does, and waits for the end. */
  private static void sortAndWait(FruitMediator m, int column) throws Exception {
    CountDownLatch sorted = new CountDownLatch(1);
    onEdt(
        () -> {
          m.model()
              .addTableModelListener(
                  e -> {
                    if (e instanceof RowsReorderedEvent) sorted.countDown();
                  });
          m.model().sort(column);
        });
    assertTrue(sorted.await(10, TimeUnit.SECONDS), "the sort never ended");
    onEdt(() -> {});
  }

  private static List<String> selected(FruitMediator m) {
    List<String> names = new ArrayList<>();
    for (int row : m.table().getSelectedRows()) {
      names.add(m.model().get(row).getInitializeObject());
    }
    return names;
  }

  @Test
  void aSortKeepsTheSelectedLinesSelectedWithoutTellingAnyone() throws Exception {
    FruitMediator m = mediator("MEDIATOR_TEST_SORT_SELECTION", "pear", "apple", "fig", "kiwi");
    onEdt(
        () -> {
          m.table().setSelectedRow(m.model().getRow("pear"));
          int kiwi = m.model().getRow("kiwi");
          m.table().addRowSelectionInterval(kiwi, kiwi);
          m.events.clear();
        });
    sortAndWait(m, 0);
    onEdt(
        () -> {
          assertEquals("apple", m.model().get(0).getInitializeObject());
          assertEquals(List.of("kiwi", "pear"), selected(m));
          assertEquals(
              m.model().getRow("kiwi"),
              m.table().getSelectionModel().getLeadSelectionIndex(),
              "the arrow keys go on from the line selected last");
          assertEquals(List.of(), m.events, "the selected lines are the same");
        });
  }

  @Test
  void aSortWithNothingSelectedSelectsNothing() throws Exception {
    FruitMediator m = mediator("MEDIATOR_TEST_SORT_NOTHING", "pear", "apple");
    sortAndWait(m, 0);
    onEdt(() -> assertEquals(List.of(), selected(m)));
  }

  @Test
  void aLineSelectedWhileTheSortRunsStaysSelectedAndARemovedOneIsGone() throws Exception {
    FruitMediator m = mediator("MEDIATOR_TEST_SORT_MEANWHILE", "pear", "apple", "fig");
    onEdt(() -> m.table().setSelectedRow(m.model().getRow("pear")));
    m.model()
        .onceWhileSorting(
            () -> {
              m.remove("pear");
              m.table().setSelectedRow(m.model().getRow("fig"));
            });
    sortAndWait(m, 0);
    onEdt(
        () -> {
          assertEquals(2, m.getSize());
          assertEquals(List.of("fig"), selected(m));
        });
  }

  @Test
  void linesAddedWhileTheSortRunsAreSortedOffTheEdt() throws Exception {
    FruitMediator m = mediator("MEDIATOR_TEST_SORT_ADDED", "pear", "apple");
    m.model().keysReadOnEdt.clear();
    m.model().onceWhileSorting(() -> m.addUnsorted("lime"));
    sortAndWait(m, 0);
    onEdt(
        () -> {
          assertEquals("apple", m.model().get(0).getInitializeObject());
          assertEquals("lime", m.model().get(1).getInitializeObject());
          assertEquals("pear", m.model().get(2).getInitializeObject());
        });
    assertEquals(Set.of(), m.model().keysReadOnEdt);
  }

  @Test
  void aSortAskedForDuringAnotherStartsFromItsResult() throws Exception {
    FruitMediator m = mediator("MEDIATOR_TEST_SORT_TWICE", "kiwi", "pear", "lime");
    CountDownLatch sorted = new CountDownLatch(2);
    onEdt(() -> m.model().addTableModelListener(e -> sorted.countDown()));
    m.model().onceWhileSorting(() -> m.model().sort(1));
    onEdt(() -> m.model().sort(0));
    assertTrue(sorted.await(10, TimeUnit.SECONDS));
    onEdt(
        () -> {
          m.table().selectAll();
          assertEquals(List.of("kiwi", "lime", "pear"), selected(m), "all have four letters");
        });
  }

  @Test
  void aSortThatPutsAnotherSelectedLineFirstTellsTheMediator() throws Exception {
    FruitMediator m = mediator("MEDIATOR_TEST_SORT_FIRST", "apple", "fig", "pear");
    onEdt(
        () -> {
          m.table().selectAll();
          assertEquals(List.of("pear", "fig", "apple"), selected(m));
          m.events.clear();
        });
    sortAndWait(m, 0);
    onEdt(() -> assertEquals(List.of("selected 0"), m.events));
  }

  @Test
  void aSortKeepsWhereARangeSelectionStarted() throws Exception {
    FruitMediator m = mediator("MEDIATOR_TEST_SORT_RANGE", "apple", "banana", "fig", "kiwi");
    onEdt(() -> m.table().changeSelection(1, 0, false, false));
    onEdt(() -> m.table().changeSelection(2, 0, false, true));
    sortAndWait(m, 0);
    onEdt(
        () -> {
          assertEquals(List.of("banana", "fig"), selected(m));
          assertEquals(2, m.table().getSelectionModel().getAnchorSelectionIndex());
          assertEquals(1, m.table().getSelectionModel().getLeadSelectionIndex());
          m.table().changeSelection(0, 0, false, true); // Shift+Up
          assertEquals(List.of("apple", "banana", "fig"), selected(m));
        });
  }

  @Test
  void aSortWhileTheMouseIsDownLeavesTheClickToItsRelease() throws Exception {
    FruitMediator m = mediator("MEDIATOR_TEST_SORT_MOUSE", "pear", "apple");
    onEdt(
        () -> {
          m.table().setSelectedRow(0);
          m.events.clear();
          m.table().getSelectionModel().setValueIsAdjusting(true);
          m.table().changeSelection(m.model().getRow("pear"), 0, false, false);
        });
    sortAndWait(m, 0);
    onEdt(
        () -> {
          assertEquals(List.of(), m.events);
          m.table().getSelectionModel().setValueIsAdjusting(false);
          assertEquals(List.of("selected 1"), m.events);
          assertEquals(List.of("pear"), selected(m));
        });
  }

  @Test
  void aLineAddedAtTheSelectedRowIsNotSelected() throws Exception {
    FruitMediator m = mediator("MEDIATOR_TEST_INSERTED", "pear", "apple");
    onEdt(
        () -> {
          m.table().setSelectedRow(0);
          m.model().add("fig", 0);
          assertEquals(List.of("apple"), selected(m));
          assertEquals(1, m.table().getSelectionModel().getLeadSelectionIndex());
        });
  }

  @Test
  void aSortThatMovesNothingDoesNotScroll() throws Exception {
    FruitMediator m = mediator("MEDIATOR_TEST_SORT_SCROLL", "pear", "lime", "kiwi", "fig");
    JViewport view = new JViewport();
    Point halfARowDown = new Point(0, m.table().getRowHeight() / 2);
    onEdt(
        () -> {
          view.setView(m.table());
          view.setSize(100, m.table().getRowHeight() * 2);
          m.table().setSize(m.table().getPreferredSize());
          m.table().setSelectedRow(0);
          view.setViewPosition(halfARowDown);
        });
    sortAndWait(m, 0);
    onEdt(() -> assertEquals(halfARowDown, view.getViewPosition()));
  }

  @Test
  void aSortAskedForDuringAFailedOneStillRuns() throws Exception {
    FruitMediator m = mediator("MEDIATOR_TEST_SORT_FAILED", "apple", "fig", "banana");
    CountDownLatch sorted = new CountDownLatch(1);
    onEdt(() -> m.model().addTableModelListener(e -> sorted.countDown()));
    m.model()
        .onceWhileSorting(
            () -> {
              m.model().sort(1);
              throw new IllegalStateException("a key that cannot be read");
            });
    onEdt(() -> m.model().sort(0));
    assertTrue(sorted.await(10, TimeUnit.SECONDS));
    onEdt(() -> assertEquals("fig", m.model().get(0).getInitializeObject()));
  }

  @Test
  void enterRunsTheActionKeyAndDeleteRemovesTheSelection() throws Exception {
    FruitMediator m = mediator("MEDIATOR_TEST_KEYS", "a", "bb");
    onEdt(
        () -> {
          m.table().setSelectedRow(0);
          Object enter =
              m.table()
                  .getInputMap(javax.swing.JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                  .get(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0));
          m.table().getActionMap().get(enter).actionPerformed(null);
          assertEquals(1, m.actionKeys);
          Object delete =
              m.table()
                  .getInputMap(javax.swing.JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                  .get(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0));
          m.table().getActionMap().get(delete).actionPerformed(null);
          assertEquals(1, m.getSize());
          m.handleMouseDoubleClick();
          assertEquals(2, m.actionKeys);
        });
  }

  @Test
  void aRightClickSelectsTheRowUnderThePointerUnlessItIsSelected() throws Exception {
    FruitMediator m = mediator("MEDIATOR_TEST_RIGHTCLICK", "a", "bb", "ccc");
    onEdt(
        () -> {
          m.table().setSize(300, 200);
          int rowHeight = m.table().getRowHeight();
          Point secondRow = new Point(10, rowHeight + rowHeight / 2);
          MouseEvent click =
              new MouseEvent(
                  m.table(),
                  MouseEvent.MOUSE_PRESSED,
                  1L,
                  0,
                  secondRow.x,
                  secondRow.y,
                  1,
                  true,
                  MouseEvent.BUTTON3);
          m.handleRightMouseClick(click);
          assertEquals(1, m.table().getSelectedRow());
          // already selected: the selection stays as it is
          m.table().addRowSelectionInterval(2, 2);
          m.handleRightMouseClick(click);
          assertEquals(2, m.table().getSelectedRows().length);
          // below the last row: nothing happens
          MouseEvent below =
              new MouseEvent(
                  m.table(), MouseEvent.MOUSE_PRESSED, 1L, 0, 10, 190, 1, true, MouseEvent.BUTTON3);
          m.handleRightMouseClick(below);
          assertEquals(2, m.table().getSelectedRows().length);
        });
  }

  @Test
  void clickingAHeaderSortsByThatColumnAndClickingAgainReversesIt() throws Exception {
    FruitMediator m = mediator("MEDIATOR_TEST_HEADER", "pear", "fig");
    onEdt(
        () -> {
          m.leftClickHeader(10);
          assertEquals(0, m.model().getSortColumn());
          assertTrue(m.model().isSortAscending());
          m.leftClickHeader(10);
          assertFalse(m.model().isSortAscending());
          m.leftClickHeader(m.table().getColumnModel().getColumn(0).getWidth() + 10);
          assertEquals(1, m.model().getSortColumn());
          // a click past the last column does nothing
          m.leftClickHeader(5000);
          assertEquals(1, m.model().getSortColumn());
        });
  }

  @Test
  void pressingAndReleasingAHeaderMarksThePressedColumn() throws Exception {
    FruitMediator m = mediator("MEDIATOR_TEST_PRESS", "pear");
    onEdt(
        () -> {
          m.table().getTableHeader().setSize(m.table().getColumnModel().getTotalColumnWidth(), 20);
          m.handleHeaderColumnPressed(new Point(10, 5));
          assertEquals(0, m.table().getPressedColumnIndex());
          m.handleHeaderColumnReleased(new Point(10, 5));
          assertEquals(-1, m.table().getPressedColumnIndex());
          m.handleHeaderColumnPressed(new Point(5000, 5));
          assertEquals(-1, m.table().getPressedColumnIndex());
        });
  }

  @Test
  void theColumnMenuListsEveryColumnAndTogglesVisibility() throws Exception {
    FruitMediator m = mediator("MEDIATOR_TEST_MENU", "pear");
    onEdt(
        () -> {
          ColumnSelectionMenu menu = new ColumnSelectionMenu(m.table());
          JPopupMenu popup = menu.getComponent();
          // revert, more options, separator, three columns
          assertEquals(6, popup.getComponentCount());
          JMenuItem revert = (JMenuItem) popup.getComponent(0);
          assertTrue(popup.getComponent(1) instanceof JMenu);
          JCheckBoxMenuItem length = (JCheckBoxMenuItem) popup.getComponent(4);
          JCheckBoxMenuItem hidden = (JCheckBoxMenuItem) popup.getComponent(5);
          assertTrue(length.getState());
          assertFalse(hidden.getState());
          assertTrue(m.table().isColumnVisible(id(m, "LENGTH")));
          length.doClick();
          assertFalse(m.table().isColumnVisible(id(m, "LENGTH")));
          hidden.doClick();
          assertTrue(m.table().isColumnVisible(id(m, "HIDDEN")));
          assertEquals(2, m.table().getColumnCount());
          assertNotNull(revert);
        });
  }

  @Test
  void theMoreOptionsMenuChangesTheTableSettings() throws Exception {
    FruitMediator m = mediator("MEDIATOR_TEST_OPTIONS", "pear");
    onEdt(
        () -> {
          JPopupMenu popup = new ColumnSelectionMenu(m.table()).getComponent();
          JMenu options = (JMenu) popup.getComponent(1);
          assertEquals(2, options.getItemCount());
          JCheckBoxMenuItem sorting = (JCheckBoxMenuItem) options.getItem(0);
          boolean before = m.table().getTableSettings().REAL_TIME_SORT.getValue();
          assertEquals(before, sorting.getState());
          sorting.doClick();
          assertEquals(!before, m.table().getTableSettings().REAL_TIME_SORT.getValue());
          m.table().getTableSettings().revertToDefault();
          assertTrue(m.table().getTableSettings().isDefault());
        });
  }

  @Test
  void hidingAColumnIsRememberedAndRevertingRestoresTheDefaults() throws Exception {
    FruitMediator m = mediator("MEDIATOR_TEST_PREFS", "pear");
    onEdt(
        () -> {
          ColumnPreferenceHandler prefs = m.table().getColumnPreferenceHandler();
          assertNotNull(prefs);
          assertTrue(prefs.isDefault());
          try {
            m.table().setColumnVisible(id(m, "LENGTH"), false);
          } catch (LastColumnException e) {
            throw new AssertionError(e);
          }
          assertFalse(prefs.isDefault());
          prefs.revertToDefault();
          assertTrue(m.table().isColumnVisible(id(m, "LENGTH")));
          assertTrue(prefs.isDefault());
          assertEquals(2, m.table().getColumnCount());
        });
  }

  @Test
  void aMovedColumnIsNoLongerTheDefaultOrder() throws Exception {
    FruitMediator m = mediator("MEDIATOR_TEST_ORDER", "pear");
    onEdt(
        () -> {
          ColumnPreferenceHandler prefs = m.table().getColumnPreferenceHandler();
          m.table().getColumnModel().moveColumn(0, 1);
          assertFalse(prefs.isDefault());
          prefs.revertToDefault();
          assertEquals(id(m, "NAME"), m.table().getColumnModel().getColumn(0).getIdentifier());
        });
  }

  @Test
  void theExtraPopupMenuOfTheMediatorIsBuiltOnRequest() throws Exception {
    FruitMediator m = mediator("MEDIATOR_TEST_POPUP", "pear");
    onEdt(
        () -> {
          JPopupMenu menu = m.createPopupMenu();
          assertEquals(1, menu.getComponentCount());
          m.setButtonEnabled(0, false);
        });
  }
}
