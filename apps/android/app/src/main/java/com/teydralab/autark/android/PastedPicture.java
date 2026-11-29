// Owns: the plain rules for a picture the keyboard hands over (KeyboardContent): the field's types with image/* added,
// what counts as an image type, and the file name the page gets. Pure Java, so the host tests run it.
// Never: Android classes.
package com.teydralab.autark.android;

import java.util.Locale;

final class PastedPicture {
    private PastedPicture() {}

    /** Named one by one as well as image/*: Samsung's keyboard struck every picture through while only the pattern stood (rc5, S9, 29.11.2026), Gboard takes either. */
    static final String[] IMAGE_TYPES = { "image/*", "image/png", "image/jpeg", "image/gif", "image/webp", "image/heic" };

    /** The field's own types with each image type added once. */
    static String[] withImages(String[] own) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (own != null) for (String type : own) if (type != null && !out.contains(type)) out.add(type);
        for (String type : IMAGE_TYPES) if (!out.contains(type)) out.add(type);
        return out.toArray(new String[0]);
    }

    /** An image type with its subtype (image/png, image/gif …), not a pattern. */
    static boolean isImage(String mime) {
        return mime != null && mime.toLowerCase(Locale.ROOT).startsWith("image/") && !mime.contains("*");
    }

    /** The name the page gets: the provider's, without a path, else "pasted-<time>.<ext>" from the type. */
    static String fileName(String display, String mime, long now) {
        String name = display == null ? "" : display.replaceAll(".*[/\\\\]", "").replaceAll("[\\x00-\\x1f]", "").trim();
        if (name.length() > 120) name = name.substring(name.length() - 120);
        if (!name.isEmpty() && name.contains(".")) return name;
        String extension = mime.substring(mime.indexOf('/') + 1).replaceAll("\\+.*", "").replaceAll("[^a-z0-9]", "");
        if (extension.equals("jpeg")) extension = "jpg";
        return (name.isEmpty() ? "pasted-" + now : name) + "." + (extension.isEmpty() ? "png" : extension);
    }
}
