package odme.odmeeditor;

import javax.swing.JFileChooser;
import javax.swing.JOptionPane;
import java.awt.Component;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/** Select and confirm the destination before preparing any project files. */
record FileExport(Function<String, Path> select, Predicate<Path> replace,
                  Consumer<Path> success, Consumer<String> error) {
    @FunctionalInterface
    interface Content {
        void write(OutputStream out) throws IOException;
    }

    static Content utf8(String text) {
        return out -> out.write(text.getBytes(StandardCharsets.UTF_8));
    }

    static Content copy(Path source) {
        return out -> Files.copy(source, out);
    }

    static FileExport dialog(Component parent) {
        return new FileExport(name -> {
            var chooser = new JFileChooser();
            chooser.setSelectedFile(new File(name));
            return chooser.showSaveDialog(parent) == JFileChooser.APPROVE_OPTION
                    ? chooser.getSelectedFile().toPath() : null;
        }, path -> JOptionPane.showConfirmDialog(parent, "Replace " + path + "?", "Export",
                JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION,
                path -> JOptionPane.showMessageDialog(parent, "File Saved Successfully.\n" + path),
                reason -> JOptionPane.showMessageDialog(parent, reason, "Export", JOptionPane.ERROR_MESSAGE));
    }

    void save(String name, Content content) {
        save(name, () -> true, content);
    }

    void save(String name, BooleanSupplier prepare, Content content) {
        Path selected = select.apply(name);
        if (selected == null) return;
        Path target = selected.toAbsolutePath();
        try {
            boolean exists = Files.exists(target, LinkOption.NOFOLLOW_LINKS);
            if (exists && !replace.test(target)) return;
            if (!prepare.getAsBoolean()) return;
            Path temp = Files.createTempFile(target.getParent(), ".odme-", ".tmp");
            try {
                try (OutputStream out = Files.newOutputStream(temp)) {
                    content.write(out);
                }
                if (exists) {
                    Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } else {
                    Files.move(temp, target);
                }
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException | RuntimeException ex) {
            String reason = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
            error.accept("Could not export " + target + ": " + reason);
            return;
        }
        success.accept(target);
    }
}
