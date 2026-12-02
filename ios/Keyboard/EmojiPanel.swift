import UIKit

/// The emoji panel in place of the letter rows: sections of `Emoji.sections`,
/// eight to a row, each section starting on a row of its own (Android
/// `KeyboardView.renderEmoji`, 3.12.92). A collection view, so only the cells
/// in sight exist - some 900 buttons at once would not fit a keyboard
/// extension's memory.
final class EmojiPanel: UIView, UICollectionViewDataSource, UICollectionViewDelegateFlowLayout {

    static let perRow = 8
    private static let rowHeight: CGFloat = 42

    let sections: [(icon: String, items: [String])]
    /// An emoji was tapped.
    var onPick: ((String) -> Void)?
    /// Another section came to the top of the panel.
    var onSection: ((Int) -> Void)?

    private let grid: UICollectionView
    private var topSection = 0

    init(sections: [(icon: String, items: [String])]) {
        self.sections = sections
        let flow = UICollectionViewFlowLayout()
        flow.minimumInteritemSpacing = 0
        flow.minimumLineSpacing = 0
        flow.sectionInset = UIEdgeInsets(top: 0, left: 0, bottom: 6, right: 0)
        grid = UICollectionView(frame: .zero, collectionViewLayout: flow)
        super.init(frame: .zero)
        grid.backgroundColor = .clear
        grid.showsVerticalScrollIndicator = true
        grid.dataSource = self
        grid.delegate = self
        grid.register(Cell.self, forCellWithReuseIdentifier: "e")
        grid.translatesAutoresizingMaskIntoConstraints = false
        addSubview(grid)
        NSLayoutConstraint.activate([
            grid.topAnchor.constraint(equalTo: topAnchor),
            grid.bottomAnchor.constraint(equalTo: bottomAnchor),
            grid.leadingAnchor.constraint(equalTo: leadingAnchor),
            grid.trailingAnchor.constraint(equalTo: trailingAnchor),
        ])
    }
    required init?(coder: NSCoder) { fatalError("init(coder:) is not used") }

    /// A category key: its section goes to the top.
    func jump(to section: Int) {
        guard sections.indices.contains(section), !sections[section].items.isEmpty else { return }
        grid.layoutIfNeeded()
        guard let at = grid.layoutAttributesForItem(at: IndexPath(item: 0, section: section)) else { return }
        let top = max(0, grid.contentSize.height - grid.bounds.height)
        grid.setContentOffset(CGPoint(x: 0, y: min(at.frame.minY, top)), animated: false)
        lit(section)
    }

    private func lit(_ section: Int) {
        guard section != topSection else { return }
        topSection = section
        onSection?(section)
    }

    // MARK: Data

    func numberOfSections(in collectionView: UICollectionView) -> Int { sections.count }

    func collectionView(_ collectionView: UICollectionView, numberOfItemsInSection section: Int) -> Int {
        sections[section].items.count
    }

    func collectionView(_ collectionView: UICollectionView,
                        cellForItemAt indexPath: IndexPath) -> UICollectionViewCell {
        let cell = collectionView.dequeueReusableCell(withReuseIdentifier: "e", for: indexPath)
        (cell as? Cell)?.label.text = sections[indexPath.section].items[indexPath.item]
        return cell
    }

    func collectionView(_ collectionView: UICollectionView, layout: UICollectionViewLayout,
                        sizeForItemAt indexPath: IndexPath) -> CGSize {
        CGSize(width: floor(collectionView.bounds.width / CGFloat(Self.perRow)), height: Self.rowHeight)
    }

    func collectionView(_ collectionView: UICollectionView, didSelectItemAt indexPath: IndexPath) {
        onPick?(sections[indexPath.section].items[indexPath.item])
    }

    /// The section of the first row in sight lights its key.
    func scrollViewDidScroll(_ scrollView: UIScrollView) {
        let probe = CGPoint(x: 4, y: scrollView.contentOffset.y + Self.rowHeight / 2)
        if let at = grid.indexPathForItem(at: probe) { lit(at.section) }
    }

    private final class Cell: UICollectionViewCell {
        let label = UILabel()

        override init(frame: CGRect) {
            super.init(frame: frame)
            label.font = .systemFont(ofSize: 28)
            label.textAlignment = .center
            label.adjustsFontSizeToFitWidth = true
            label.minimumScaleFactor = 0.6
            label.frame = contentView.bounds
            label.autoresizingMask = [.flexibleWidth, .flexibleHeight]
            contentView.addSubview(label)
        }
        required init?(coder: NSCoder) { fatalError("init(coder:) is not used") }

        /// A tapped emoji answers the touch, like a key.
        override var isHighlighted: Bool {
            didSet {
                contentView.backgroundColor = isHighlighted ? .systemGray3 : .clear
                contentView.layer.cornerRadius = 6
            }
        }
    }
}
