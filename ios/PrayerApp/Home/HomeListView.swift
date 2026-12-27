import PrayerKit
import SwiftUI

struct HomeListView: View {
    let scope: HomeListScope
    @Environment(AppServices.self) private var services
    @State private var model: HomeListModel?

    init(scope: HomeListScope) {
        self.scope = scope
    }

    var body: some View {
        content
            // Home's second column shows the same prayers, so a UI test looks for them in here.
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("HomeList")
            .pageColor()
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .onAppear { model?.load() }
            .onChange(of: services.confidential.isUnlocked) { model?.load() }
            .onChange(of: services.confidential.relockCount) {
                if let id = model?.pendingDelete?.record.id, ProtectedContent(services).hidesPrayer(id) {
                    model?.pendingDelete = nil
                }
            }
            .task {
                if model == nil {
                    model = HomeListModel(
                        scope: scope, database: services.database,
                        overdueDayThreshold: services.preferences.overdueDayThreshold,
                        isSessionUnlocked: { services.confidential.isUnlocked })
                }
                model?.load()
            }
    }

    private var title: LocalizedStringResource {
        switch scope {
        case .overdue: "It’s Been a While"
        case .unanswered: "Unanswered"
        case .activeCards: "Active Cards"
        case .answeredOnThisDay: "Answered on This Day"
        }
    }

    @ViewBuilder
    private var content: some View {
        if let model {
            if model.loadFailed {
                ContentUnavailableView {
                    Label("Can't Load Prayers", systemImage: "exclamationmark.triangle")
                } actions: {
                    Button("Try Again") { model.load() }
                        .stateButtonStyle()
                        .prominentLabel()
                }
            } else if model.isEmpty {
                emptyState
            } else {
                list(model)
            }
        } else {
            ProgressView()
        }
    }

    @ViewBuilder
    private var emptyState: some View {
        switch scope {
        case .overdue: ContentUnavailableView("All Prayed For", systemImage: "clock.fill")
        case .unanswered: ContentUnavailableView("No Unanswered Prayers", systemImage: "circle")
        case .activeCards: ContentUnavailableView("No Active Cards", systemImage: "rectangle.stack.fill")
        case .answeredOnThisDay: ContentUnavailableView("No Answered Prayers", systemImage: "checkmark.circle")
        }
    }

    private func list(_ model: HomeListModel) -> some View {
        List {
            ForEach(model.sections ?? []) { section in
                Section {
                    ForEach(section.items, id: \.record.id) { item in
                        NavigationLink(value: HomeRoute.prayer(id: item.record.id)) {
                            PrayerListRow(
                                prayer: item.record, cardTitle: item.cardTitle,
                                isImported: item.record.isImported ?? false)
                        }
                        .prayerRowActions(
                            item,
                            setAnswered: {
                                model.setAnswered(item, answered: $0)
                                services.reconcileReminders()
                            },
                            requestDelete: { model.pendingDelete = item })
                    }
                } header: {
                    if let title = section.title {
                        Text(verbatim: title)
                            .foregroundStyle(.secondaryText)
                            .accessibilityAddTraits(.isHeader)
                    }
                }
            }
        }
        .deletePrayerDialog(
            isPresented: Binding(get: { model.pendingDelete != nil }, set: { if !$0 { model.pendingDelete = nil } }),
            title: model.pendingDelete?.record.title ?? ""
        ) {
            model.confirmDelete()
            services.reconcileReminders()
        }
        .alert(
            "Couldn't Update Prayer",
            isPresented: Binding(get: { model.errorMessage != nil }, set: { if !$0 { model.errorMessage = nil } })
        ) {
            Button("OK") {}
        } message: {
            Text(model.errorMessage ?? "")
        }
    }
}
