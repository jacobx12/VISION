package sk.vision.assistant;

final class SearchIntent {
    static boolean search(String raw) {
        String q=Commands.fold(raw);
        return q.matches(".*\\b(najdi|vyhladaj|hladaj|vyhlada|search|find|pozri)\\b.*")
                && q.matches(".*\\b(internet|internete|webe|web|online|sources|sources|google)\\b.*");
    }
}
