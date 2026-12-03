#include "geometry.hpp"
#include "solid.hpp"
#include <cmath>
#include <iostream>
#include <stdexcept>
#include <chrono>

void require(bool value) {if(!value)throw std::runtime_error("Geometry query assertion failed");}
int main() {
    auto boxes=phyworks::Geometry::boxes({0,0,0,1,1,1, 1,0,0,2,1,1, 3,0,0,4,1,1});
    require(std::abs(boxes.exit_distance({{.001,.5,.5},{1,0,0},6})-1.999)<1e-6);
    require(std::isinf(boxes.exit_distance({{2.5,.5,.5},{1,0,0},6})));
    require(std::isinf(boxes.exit_distance({{.001,.5,.5},{1,0,0},1})));
    auto mesh=phyworks::Geometry::mesh({0,0,0,0,1,0,0,0,1, 2,0,0,2,1,0,2,0,1},{0,2,1,3,4,5});
    require(std::abs(mesh.exit_distance({{.001,.2,.2},{1,0,0},4})-1.999)<1e-6);
    require(std::abs(mesh.exit_distance({{1.999,.2,.2},{-1,0,0},4})-1.999)<1e-6);
    require(std::isinf(mesh.exit_distance({{.001,2,2},{1,0,0},4})));
    auto entry=mesh.raycast({{-1,.2,.2},{1,0,0},4});
    require(std::abs(entry.distance-1)<1e-10&&std::abs(entry.position.x)<1e-10&&entry.normal.x==-1);
    auto reverse_entry=mesh.raycast({{3,.2,.2},{-1,0,0},4});
    require(std::abs(reverse_entry.distance-1)<1e-10&&reverse_entry.normal.x==1);
    require(std::isinf(mesh.raycast({{.001,.2,.2},{1,0,0},4}).distance));
    bool invalid_ray=false;try{mesh.raycast({{0,0,0},{2,0,0},4});}catch(const std::invalid_argument&){invalid_ray=true;}require(invalid_ray);
    invalid_ray=false;try{mesh.raycast({{1000001,0,0},{1,0,0},4});}catch(const std::invalid_argument&){invalid_ray=true;}require(invalid_ray);
    auto projected = mesh.project({.1,.2,.3},{-1,0,0});
    require(projected.triangle == 0 && std::abs(projected.distance_squared-.01)<1e-10);
    require(std::abs(projected.weights[0]-.5)<1e-10 && std::abs(projected.weights[1]-.3)<1e-10);
    auto vertex_projection = mesh.project({-.1,-1,-1},{0,0,0});
    require(vertex_projection.triangle == 0 && std::abs(vertex_projection.weights[0]-1)<1e-10);
    auto seam = phyworks::Geometry::mesh({0,0,0, 1,0,0, 0,1,0}, {0,1,2,0,2,1});
    require(seam.project({.2,.2,0},{0,0,1}).triangle == 0);
    require(seam.project({.2,.2,0},{0,0,-1}).triangle == 1);
    bool rejected=false;try{phyworks::Geometry::mesh({0,0,0,1,0,0,0,1,0},{0,1,99});}catch(const std::invalid_argument&){rejected=true;}require(rejected);
    std::cout<<"PHYWORKS_GEOMETRY_PASS union, gap, BVH mesh exits, reverse rays, invalid input\n";
    auto cube=manifold::Manifold::Cube({1,1,1},true);
    phyworks::Solid solid(cube);
    double before=solid.volume();
    require(std::abs(before-1)<1e-6);
    double after=solid.subtract_tunnel({-.5,0,0},{.5,0,0},.02,.08,24);
    require(after<before&&after>.95);
    auto damaged=solid.export_mesh();
    require(damaged.triangles.size()>36);
    phyworks::Solid reconstructed(damaged.vertices,damaged.triangles);
    require(std::abs(reconstructed.volume()-after)<1e-6);
    auto query=phyworks::Geometry::mesh(damaged.vertices,damaged.triangles);
    require(std::isinf(query.raycast({{-1,0,0},{1,0,0},2}).distance));
    auto intact=query.raycast({{-1,.3,0},{1,0,0},2});
    require(std::abs(intact.distance-.5)<1e-6&&intact.normal.x<-.999);
    auto inner_wall=query.raycast({{0,0,0},{0,1,0},2});
    require(inner_wall.distance>.02&&inner_wall.distance<.09&&inner_wall.normal.y<-.9);
    require(std::isinf(query.exit_distance({{-.6,0,0},{1,0,0},2})));
    require(std::isfinite(query.exit_distance({{-.499,.3,0},{1,0,0},2})));
    auto halves=solid.split_by_plane({0,1,0},0);
    require(!halves.first.IsEmpty()&&!halves.second.IsEmpty());
    require(std::abs(halves.first.Volume()+halves.second.Volume()-after)<1e-6);
    bool bad=false;
    try{solid.subtract_tunnel({0,0,0},{0,0,0},.1,.2,24);}catch(const std::invalid_argument&){bad=true;}
    require(bad&&std::abs(solid.volume()-after)<1e-9);
    std::cout<<"PHYWORKS_SOLID_PASS tapered tunnel, exact front-face hole miss, inner wall hit, closed mesh roundtrip, preserved neighbor, volume-conserving split\n";
    phyworks::Solid repeated(manifold::Manifold::Cube({1,1,1},true));
    auto started=std::chrono::steady_clock::now();
    double previous=repeated.volume();
    for(int i=0;i<32;i++) {
        double y=-.35+.1*(i%8),z=-.3+.2*(i/8);
        double remaining=repeated.subtract_tunnel({-.5,y,z},{.5,y,z},.008,.018,16);
        require(remaining<previous);previous=remaining;
    }
    auto micros=std::chrono::duration_cast<std::chrono::microseconds>(std::chrono::steady_clock::now()-started).count();
    std::cout<<"PHYWORKS_CSG_BENCH cuts=32 triangles="<<repeated.export_mesh().triangles.size()/3<<" total_us="<<micros<<"\n";
}
