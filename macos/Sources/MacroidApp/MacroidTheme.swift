import AppKit
import SwiftUI

/// Shared spacing, type, and surface tokens for the menu bar, pairing, and settings.
enum MacroidTheme {
    static let popoverWidth: CGFloat = 368
    static let popoverMaxHeight: CGFloat = 560
    static let pairingWidth: CGFloat = 440
    static let settingsMinWidth: CGFloat = 680
    static let settingsMinHeight: CGFloat = 500

    static let inset: CGFloat = 14
    static let stack: CGFloat = 14
    static let tight: CGFloat = 8
    static let cardPadding: CGFloat = 12
    static let cardRadius: CGFloat = 11
    static let controlRadius: CGFloat = 7

    static let background = dynamic(light: 0xF5F5F7, dark: 0x101114)
    static let sidebar = dynamic(light: 0xEBEBEF, dark: 0x16171B)
    static let cardFill = dynamic(light: 0xFFFFFF, dark: 0x17181C)
    static let cardStroke = Color.primary.opacity(0.09)
    static let divider = Color.primary.opacity(0.07)
    static let controlFill = Color.primary.opacity(0.06)
    static let selectedFill = Color.primary.opacity(0.10)
    static let secondaryText = dynamic(light: 0x62656D, dark: 0x8E929B)

    static let accent = dynamic(light: 0x0A6FD8, dark: 0x4DA8FF)
    static let success = dynamic(light: 0x17884F, dark: 0x3DD68C)
    static let warning = dynamic(light: 0xB86E00, dark: 0xF5A524)
    static let danger = dynamic(light: 0xC93434, dark: 0xF87171)

    static let accentFill = accent.opacity(0.10)
    static let successFill = success.opacity(0.10)
    static let warningFill = warning.opacity(0.10)
    static let errorFill = danger.opacity(0.10)

    private static func dynamic(light: Int, dark: Int) -> Color {
        Color(nsColor: NSColor(name: nil) { appearance in
            let hex = appearance.bestMatch(from: [.aqua, .darkAqua]) == .darkAqua ? dark : light
            return NSColor(
                srgbRed: CGFloat((hex >> 16) & 0xFF) / 255,
                green: CGFloat((hex >> 8) & 0xFF) / 255,
                blue: CGFloat(hex & 0xFF) / 255,
                alpha: 1
            )
        })
    }
}

enum MacroidCardEmphasis {
    case standard
    case accent
    case success
    case warning
    case error

    var tint: Color? {
        switch self {
        case .standard: return nil
        case .accent: return MacroidTheme.accent
        case .success: return MacroidTheme.success
        case .warning: return MacroidTheme.warning
        case .error: return MacroidTheme.danger
        }
    }
}

struct MacroidCard<Content: View>: View {
    var emphasis: MacroidCardEmphasis = .standard
    @ViewBuilder var content: () -> Content

    var body: some View {
        content()
            .macroidCard(emphasis)
    }
}

/// A titled card whose rows run edge to edge, separated by `MacroidDivider`.
struct MacroidGroup<Content: View>: View {
    var title: String?
    var accessory: AnyView?
    @ViewBuilder var content: () -> Content

    init(_ title: String? = nil, @ViewBuilder content: @escaping () -> Content) {
        self.title = title
        self.content = content
    }

    init<Accessory: View>(
        _ title: String,
        @ViewBuilder accessory: () -> Accessory,
        @ViewBuilder content: @escaping () -> Content
    ) {
        self.title = title
        self.accessory = AnyView(accessory())
        self.content = content
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 7) {
            if let title {
                MacroidSectionHeader(title, accessory: accessory)
                    .padding(.horizontal, 4)
            }
            VStack(alignment: .leading, spacing: 0, content: content)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(MacroidTheme.cardFill, in: RoundedRectangle(cornerRadius: MacroidTheme.cardRadius, style: .continuous))
                .overlay {
                    RoundedRectangle(cornerRadius: MacroidTheme.cardRadius, style: .continuous)
                        .strokeBorder(MacroidTheme.cardStroke, lineWidth: 1)
                }
        }
    }
}

struct MacroidDivider: View {
    var body: some View {
        Rectangle()
            .fill(MacroidTheme.divider)
            .frame(height: 1)
            .padding(.horizontal, MacroidTheme.cardPadding)
    }
}

/// Title and description on the left, a control on the right.
struct MacroidRow<Trailing: View>: View {
    var symbol: String?
    let title: String
    var subtitle: String?
    @ViewBuilder var trailing: () -> Trailing

    var body: some View {
        HStack(alignment: .center, spacing: 10) {
            if let symbol {
                Image(systemName: symbol)
                    .font(.system(size: 13))
                    .foregroundStyle(MacroidTheme.secondaryText)
                    .frame(width: 18)
                    .accessibilityHidden(true)
            }
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                    .font(.system(size: 13, weight: .medium))
                if let subtitle {
                    Text(subtitle)
                        .font(.system(size: 11.5))
                        .foregroundStyle(MacroidTheme.secondaryText)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
            Spacer(minLength: 8)
            trailing()
        }
        .padding(.horizontal, MacroidTheme.cardPadding)
        .padding(.vertical, 10)
    }
}

extension MacroidRow where Trailing == EmptyView {
    init(symbol: String? = nil, title: String, subtitle: String? = nil) {
        self.init(symbol: symbol, title: title, subtitle: subtitle) { EmptyView() }
    }
}

struct MacroidSwitchStyle: ToggleStyle {
    func makeBody(configuration: Configuration) -> some View {
        HStack(spacing: 10) {
            configuration.label
            Button {
                configuration.isOn.toggle()
            } label: {
                Capsule()
                    .fill(configuration.isOn ? MacroidTheme.accent : Color.primary.opacity(0.14))
                    .frame(width: 34, height: 20)
                    .overlay(alignment: configuration.isOn ? .trailing : .leading) {
                        Circle()
                            .fill(.white)
                            .frame(width: 16, height: 16)
                            .padding(2)
                            .shadow(color: .black.opacity(0.25), radius: 1, y: 1)
                    }
                    .animation(.easeOut(duration: 0.14), value: configuration.isOn)
                    .contentShape(Capsule())
            }
            .buttonStyle(.plain)
        }
        .accessibilityRepresentation {
            Toggle(isOn: configuration.$isOn) { configuration.label }
        }
    }
}

struct MacroidButtonStyle: ButtonStyle {
    enum Kind {
        case primary
        case secondary
        case link
    }

    var kind: Kind = .secondary

    func makeBody(configuration: Configuration) -> some View {
        MacroidButtonBody(configuration: configuration, kind: kind)
    }
}

private struct MacroidButtonBody: View {
    let configuration: ButtonStyle.Configuration
    let kind: MacroidButtonStyle.Kind
    @Environment(\.isEnabled) private var isEnabled
    @State private var hovering = false

    var body: some View {
        configuration.label
            .font(.system(size: 12, weight: .medium))
            .lineLimit(1)
            .padding(.horizontal, kind == .link ? 2 : 11)
            .padding(.vertical, kind == .link ? 2 : 6)
            .foregroundStyle(foreground)
            .background {
                if kind != .link {
                    RoundedRectangle(cornerRadius: MacroidTheme.controlRadius, style: .continuous)
                        .fill(fill)
                        .overlay {
                            RoundedRectangle(cornerRadius: MacroidTheme.controlRadius, style: .continuous)
                                .strokeBorder(kind == .primary ? Color.clear : MacroidTheme.cardStroke)
                        }
                }
            }
            .contentShape(Rectangle())
            .opacity(isEnabled ? (configuration.isPressed ? 0.7 : 1) : 0.4)
            .onHover { hovering = $0 }
    }

    private var foreground: Color {
        switch kind {
        case .primary: return .white
        case .secondary: return .primary
        case .link: return hovering && isEnabled ? .primary : MacroidTheme.secondaryText
        }
    }

    private var fill: Color {
        if kind == .primary { return MacroidTheme.accent.opacity(hovering ? 0.85 : 1) }
        return hovering && isEnabled ? MacroidTheme.selectedFill : MacroidTheme.controlFill
    }
}

extension ButtonStyle where Self == MacroidButtonStyle {
    static var macroid: MacroidButtonStyle { MacroidButtonStyle() }
    static var macroidPrimary: MacroidButtonStyle { MacroidButtonStyle(kind: .primary) }
    static var macroidLink: MacroidButtonStyle { MacroidButtonStyle(kind: .link) }
}

struct MacroidSegmented<Value: Hashable>: View {
    @Binding var selection: Value
    let options: [Value]
    let label: (Value) -> String

    var body: some View {
        HStack(spacing: 2) {
            ForEach(options, id: \.self) { option in
                Button {
                    selection = option
                } label: {
                    Text(label(option))
                        .font(.system(size: 11.5, weight: .medium))
                        .foregroundStyle(selection == option ? Color.primary : MacroidTheme.secondaryText)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 4)
                        .background(
                            selection == option ? MacroidTheme.selectedFill : Color.clear,
                            in: RoundedRectangle(cornerRadius: 5, style: .continuous)
                        )
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(selection == option ? .isSelected : [])
            }
        }
        .padding(2)
        .background(MacroidTheme.controlFill, in: RoundedRectangle(cornerRadius: MacroidTheme.controlRadius, style: .continuous))
    }
}

struct MacroidSectionHeader: View {
    let title: String
    var accessory: AnyView? = nil

    init(_ title: String, accessory: AnyView? = nil) {
        self.title = title
        self.accessory = accessory
    }

    var body: some View {
        HStack(alignment: .firstTextBaseline) {
            Text(title)
                .font(.system(size: 12, weight: .semibold))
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
        VStack(spacing: 6) {
            Image(systemName: symbol)
                .font(.title3)
                .foregroundStyle(MacroidTheme.secondaryText)
                .accessibilityHidden(true)
            Text(title)
                .font(.system(size: 12.5, weight: .medium))
            Text(message)
                .font(.system(size: 11.5))
                .foregroundStyle(MacroidTheme.secondaryText)
                .multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 12)
        .padding(.horizontal, MacroidTheme.cardPadding)
        .accessibilityElement(children: .combine)
    }
}

struct MacroidStatusBanner: View {
    let text: String
    let isError: Bool

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: 8) {
            Image(systemName: isError ? "exclamationmark.triangle.fill" : "info.circle")
                .foregroundStyle(isError ? MacroidTheme.danger : MacroidTheme.secondaryText)
                .accessibilityHidden(true)
            Text(text)
                .foregroundStyle(isError ? MacroidTheme.danger : MacroidTheme.secondaryText)
                .fixedSize(horizontal: false, vertical: true)
            Spacer(minLength: 0)
        }
        .font(.system(size: 11.5))
        .padding(.horizontal, 10)
        .padding(.vertical, 7)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(
            (isError ? MacroidTheme.errorFill : MacroidTheme.controlFill),
            in: RoundedRectangle(cornerRadius: MacroidTheme.controlRadius, style: .continuous)
        )
        .accessibilityLabel(isError ? "Error. \(text)" : text)
    }
}

/// A tinted card for things that need attention, with its actions underneath.
struct MacroidNotice<Actions: View>: View {
    var emphasis: MacroidCardEmphasis
    var symbol: String
    let title: String
    let message: String
    @ViewBuilder var actions: () -> Actions

    var body: some View {
        HStack(alignment: .top, spacing: 10) {
            Image(systemName: symbol)
                .font(.system(size: 13, weight: .semibold))
                .foregroundStyle(emphasis.tint ?? MacroidTheme.secondaryText)
                .frame(width: 18)
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 4) {
                Text(title)
                    .font(.system(size: 13, weight: .medium))
                Text(message)
                    .font(.system(size: 11.5))
                    .foregroundStyle(MacroidTheme.secondaryText)
                    .fixedSize(horizontal: false, vertical: true)
                actions()
                    .padding(.top, 4)
            }
            Spacer(minLength: 0)
        }
        .macroidCard(emphasis)
        .accessibilityElement(children: .contain)
    }
}

private struct MacroidHoverHighlight: ViewModifier {
    @State private var hovering = false

    func body(content: Content) -> some View {
        content
            .background(hovering ? MacroidTheme.controlFill : Color.clear)
            .onHover { hovering = $0 }
    }
}

extension View {
    func macroidHoverHighlight() -> some View {
        modifier(MacroidHoverHighlight())
    }

    func macroidCard(_ emphasis: MacroidCardEmphasis = .standard) -> some View {
        let shape = RoundedRectangle(cornerRadius: MacroidTheme.cardRadius, style: .continuous)
        return padding(MacroidTheme.cardPadding)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background {
                shape.fill(MacroidTheme.cardFill)
                if let tint = emphasis.tint {
                    shape.fill(tint.opacity(0.07))
                }
            }
            .overlay {
                shape.strokeBorder(emphasis.tint?.opacity(0.28) ?? MacroidTheme.cardStroke, lineWidth: 1)
            }
    }
}
