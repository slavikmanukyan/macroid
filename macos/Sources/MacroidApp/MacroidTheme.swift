import SwiftUI

/// Shared spacing, type, and surface tokens for the menu bar, pairing, and settings.
enum MacroidTheme {
    static let popoverWidth: CGFloat = 368
    static let popoverMaxHeight: CGFloat = 560
    static let pairingWidth: CGFloat = 440
    static let settingsMinWidth: CGFloat = 680
    static let settingsMinHeight: CGFloat = 500

    static let inset: CGFloat = 16
    static let stack: CGFloat = 12
    static let tight: CGFloat = 8
    static let cardPadding: CGFloat = 14
    static let cardRadius: CGFloat = 12
    static let controlRadius: CGFloat = 8

    static let cardFill = Color.primary.opacity(0.045)
    static let cardStroke = Color.primary.opacity(0.08)
    static let accentFill = Color.accentColor.opacity(0.10)
    static let successFill = Color.green.opacity(0.12)
    static let warningFill = Color.orange.opacity(0.12)
    static let errorFill = Color.red.opacity(0.10)
}

enum MacroidCardEmphasis {
    case standard
    case accent
    case success
    case warning
    case error

    var fill: Color {
        switch self {
        case .standard: return MacroidTheme.cardFill
        case .accent: return MacroidTheme.accentFill
        case .success: return MacroidTheme.successFill
        case .warning: return MacroidTheme.warningFill
        case .error: return MacroidTheme.errorFill
        }
    }
}

struct MacroidCard<Content: View>: View {
    var emphasis: MacroidCardEmphasis = .standard
    @ViewBuilder var content: () -> Content

    var body: some View {
        content()
            .padding(MacroidTheme.cardPadding)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(emphasis.fill, in: RoundedRectangle(cornerRadius: MacroidTheme.cardRadius, style: .continuous))
            .overlay {
                RoundedRectangle(cornerRadius: MacroidTheme.cardRadius, style: .continuous)
                    .strokeBorder(MacroidTheme.cardStroke, lineWidth: 1)
            }
    }
}

struct MacroidSectionHeader: View {
    let title: String
    var accessory: AnyView? = nil

    init(_ title: String) {
        self.title = title
    }

    init<Accessory: View>(_ title: String, @ViewBuilder accessory: () -> Accessory) {
        self.title = title
        self.accessory = AnyView(accessory())
    }

    var body: some View {
        HStack(alignment: .firstTextBaseline) {
            Text(title)
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(.primary)
            Spacer(minLength: 8)
            if let accessory {
                accessory
            }
        }
    }
}

struct MacroidEmptyState: View {
    let symbol: String
    let title: String
    let message: String

    var body: some View {
        VStack(spacing: 8) {
            Image(systemName: symbol)
                .font(.title2)
                .foregroundStyle(.secondary)
                .accessibilityHidden(true)
            Text(title)
                .font(.subheadline.weight(.semibold))
            Text(message)
                .font(.caption)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 10)
        .accessibilityElement(children: .combine)
    }
}

struct MacroidStatusBanner: View {
    let text: String
    let isError: Bool

    var body: some View {
        HStack(alignment: .top, spacing: 8) {
            Image(systemName: isError ? "exclamationmark.triangle.fill" : "info.circle.fill")
                .foregroundStyle(isError ? Color.red : Color.secondary)
                .accessibilityHidden(true)
            Text(text)
                .font(.caption)
                .foregroundStyle(isError ? Color.red : Color.secondary)
                .fixedSize(horizontal: false, vertical: true)
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 8)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(
            (isError ? MacroidTheme.errorFill : MacroidTheme.cardFill),
            in: RoundedRectangle(cornerRadius: MacroidTheme.controlRadius, style: .continuous)
        )
        .accessibilityLabel(isError ? "Error. \(text)" : text)
    }
}

extension View {
    func macroidCard(_ emphasis: MacroidCardEmphasis = .standard) -> some View {
        padding(MacroidTheme.cardPadding)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(emphasis.fill, in: RoundedRectangle(cornerRadius: MacroidTheme.cardRadius, style: .continuous))
            .overlay {
                RoundedRectangle(cornerRadius: MacroidTheme.cardRadius, style: .continuous)
                    .strokeBorder(MacroidTheme.cardStroke, lineWidth: 1)
            }
    }
}
